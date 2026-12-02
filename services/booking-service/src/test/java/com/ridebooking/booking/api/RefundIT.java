package com.ridebooking.booking.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ridebooking.booking.BookingIntegrationTest;
import com.ridebooking.booking.FakePaymentGateway.Mode;
import com.ridebooking.booking.domain.Payment;
import com.ridebooking.booking.domain.RefundStatus;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

/** Admins refund paid trips in full or in part; the money can never go back twice or exceed what was paid. */
class RefundIT extends BookingIntegrationTest {

    final UUID alice = UUID.randomUUID();
    final UUID dave = UUID.randomUUID();
    final UUID admin = UUID.randomUUID();

    private UUID paidTrip() throws Exception {
        UUID ride = startedTrip(alice, dave);
        mvc.perform(post("/bookings/" + ride + "/complete").with(driver(dave))).andExpect(status().isOk());
        return ride;
    }

    private ResultActions refund(UUID ride, String key, String body) throws Exception {
        return mvc.perform(post("/bookings/" + ride + "/refunds").with(admin(admin)).header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private Payment payment(UUID ride) {
        return payments.findByBookingId(ride).orElseThrow();
    }

    @Test
    void anAdminRefundsThePartOfAPaidTrip() throws Exception {
        UUID ride = paidTrip();

        refund(ride, "refund-key-0001", "{\"amount\":20.00,\"reason\":\"Route was longer than needed\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.amount").value(20.00))
                .andExpect(jsonPath("$.reference").value(org.hamcrest.Matchers.startsWith("FAKE-RF-")));

        assertThat(payment(ride).getRefundedAmount()).isEqualByComparingTo("20.00");
        assertThat(gateway.distinctRefunds()).isEqualTo(1);
    }

    @Test
    void leavingTheAmountOutRefundsEverythingThatIsLeft() throws Exception {
        UUID ride = paidTrip();
        refund(ride, "refund-key-0001", "{\"amount\":20.00,\"reason\":\"Goodwill\"}").andExpect(status().isCreated());

        refund(ride, "refund-key-0002", "{\"reason\":\"Rest of the fare\"}").andExpect(status().isCreated());

        Payment p = payment(ride);
        assertThat(p.getRefundedAmount()).isEqualByComparingTo(p.getAmount());
        refund(ride, "refund-key-0003", "{\"reason\":\"Again\"}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("REFUND_NOT_ALLOWED"));
    }

    @Test
    void repeatingTheSameRequestRefundsOnce() throws Exception {
        UUID ride = paidTrip();
        String body = "{\"amount\":20.00,\"reason\":\"Goodwill\"}";

        refund(ride, "refund-key-0001", body).andExpect(status().isCreated());
        refund(ride, "refund-key-0001", body).andExpect(status().isOk()).andExpect(header().string("Idempotent-Replayed", "true"));

        assertThat(payment(ride).getRefundedAmount()).isEqualByComparingTo("20.00");
        assertThat(gateway.distinctRefunds()).isEqualTo(1);
    }

    @Test
    void theSameKeyWithADifferentAmountIsRefused() throws Exception {
        UUID ride = paidTrip();
        refund(ride, "refund-key-0001", "{\"amount\":20.00,\"reason\":\"Goodwill\"}").andExpect(status().isCreated());

        refund(ride, "refund-key-0001", "{\"amount\":50.00,\"reason\":\"Goodwill\"}").andExpect(status().isUnprocessableEntity());

        assertThat(payment(ride).getRefundedAmount()).isEqualByComparingTo("20.00");
    }

    @Test
    void youCannotRefundMoreThanWasPaid() throws Exception {
        UUID ride = paidTrip();

        refund(ride, "refund-key-0001", "{\"amount\":100000.00,\"reason\":\"Too much\"}").andExpect(status().isConflict());

        assertThat(payment(ride).getRefundedAmount()).isEqualByComparingTo("0");
        assertThat(gateway.refundCalls()).isZero();
    }

    @Test
    void badAmountsAndMissingKeysAreRejected() throws Exception {
        UUID ride = paidTrip();

        refund(ride, "refund-key-0001", "{\"amount\":-5,\"reason\":\"x\"}").andExpect(status().isBadRequest());
        refund(ride, "refund-key-0001", "{\"amount\":1.005,\"reason\":\"x\"}").andExpect(status().isBadRequest());
        refund(ride, "refund-key-0001", "{\"amount\":5}").andExpect(status().isBadRequest());
        mvc.perform(post("/bookings/" + ride + "/refunds").with(admin(admin)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"no key\"}")).andExpect(status().isBadRequest());
    }

    @Test
    void ridersAndDriversCannotIssueRefunds() throws Exception {
        UUID ride = paidTrip();
        String body = "{\"reason\":\"I want my money\"}";

        mvc.perform(post("/bookings/" + ride + "/refunds").with(rider(alice)).header("Idempotency-Key", "refund-key-0001")
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
        mvc.perform(post("/bookings/" + ride + "/refunds").with(driver(dave)).header("Idempotency-Key", "refund-key-0001")
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
        assertThat(gateway.refundCalls()).isZero();
    }

    @Test
    void aTripThatWasNeverPaidCannotBeRefunded() throws Exception {
        gateway.mode(Mode.DECLINE);
        UUID ride = paidTrip(); // the automatic charge was declined
        gateway.mode(Mode.APPROVE);

        refund(ride, "refund-key-0001", "{\"reason\":\"Nothing was taken\"}").andExpect(status().isConflict());
        assertThat(gateway.refundCalls()).isZero();
    }

    @Test
    void aDeclinedRefundReleasesTheMoneyAndCanBeTriedAgainWithANewKey() throws Exception {
        UUID ride = paidTrip();
        gateway.mode(Mode.DECLINE);

        refund(ride, "refund-key-0001", "{\"amount\":20.00,\"reason\":\"Goodwill\"}").andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("FAILED"));
        assertThat(payment(ride).getRefundedAmount()).isEqualByComparingTo("0");

        gateway.mode(Mode.APPROVE);
        refund(ride, "refund-key-0002", "{\"amount\":20.00,\"reason\":\"Goodwill\"}").andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"));
        assertThat(payment(ride).getRefundedAmount()).isEqualByComparingTo("20.00");
    }

    @Test
    void whenTheProviderIsDownTheMoneyIsHeldAndARepeatCompletesItWithoutRefundingTwice() throws Exception {
        UUID ride = paidTrip();
        gateway.mode(Mode.DOWN);
        String body = "{\"amount\":20.00,\"reason\":\"Goodwill\"}";

        refund(ride, "refund-key-0001", body).andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("PENDING"));
        assertThat(payment(ride).getRefundedAmount()).isEqualByComparingTo("20.00"); // held back: cannot be refunded again meanwhile

        gateway.mode(Mode.APPROVE);
        refund(ride, "refund-key-0001", body).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("SUCCEEDED"));

        assertThat(payment(ride).getRefundedAmount()).isEqualByComparingTo("20.00");
        assertThat(gateway.distinctRefunds()).isEqualTo(1);
        assertThat(refunds.findAll()).singleElement().satisfies(r -> assertThat(r.getStatus()).isEqualTo(RefundStatus.SUCCEEDED));
    }

    @Test
    void theRiderSeesTheirRefundAndTheyAreNotifiedOnce() throws Exception {
        UUID ride = paidTrip();
        refund(ride, "refund-key-0001", "{\"amount\":20.00,\"reason\":\"Goodwill\"}").andExpect(status().isCreated());

        mvc.perform(get("/bookings/" + ride + "/refunds").with(rider(alice))).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].status").value("SUCCEEDED"))
                .andExpect(jsonPath("$[0].reason").value("Goodwill"));
        mvc.perform(get("/bookings/" + ride + "/refunds").with(rider(UUID.randomUUID()))).andExpect(status().isNotFound());
        assertThat(outbox.findAll()).filteredOn(e -> e.getPayload().contains("PAYMENT_REFUNDED")).hasSize(1);
    }
}
