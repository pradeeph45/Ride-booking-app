package com.ridebooking.booking.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ridebooking.booking.BookingIntegrationTest;
import com.ridebooking.booking.FakePaymentGateway.Mode;
import com.ridebooking.booking.domain.CreditNote;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.ResultActions;

/** Every successful refund of an invoiced fare gets a numbered credit note that adds up, using the invoice tax rate. */
@TestPropertySource(properties = "ridebooking.payments.tax-rate=0.05")
class CreditNoteIT extends BookingIntegrationTest {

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

    @Test
    void aSuccessfulRefundGetsACreditNoteThatMatchesTheInvoiceTaxRate() throws Exception {
        UUID ride = paidTrip();

        refund(ride, "refund-key-0001", "{\"amount\":21.00,\"reason\":\"Goodwill\"}").andExpect(status().isCreated());

        CreditNote note = creditNotes.findByBookingIdOrderByIssuedAtAsc(ride).get(0);
        assertThat(note.getCreditNoteNumber()).isEqualTo("CN-000001");
        assertThat(note.getInvoiceNumber()).isEqualTo("INV-000001");
        assertThat(note.getTotal()).isEqualByComparingTo("21.00");
        assertThat(note.getSubtotal()).isEqualByComparingTo("20.00");
        assertThat(note.getTaxAmount()).isEqualByComparingTo("1.00");
        assertThat(note.getSubtotal().add(note.getTaxAmount())).isEqualByComparingTo(note.getTotal());
    }

    @Test
    void eachRefundGetsItsOwnNumberAndRepeatsDoNotIssueAnother() throws Exception {
        UUID ride = paidTrip();
        String body = "{\"amount\":10.00,\"reason\":\"Goodwill\"}";

        refund(ride, "refund-key-0001", body).andExpect(status().isCreated());
        refund(ride, "refund-key-0001", body).andExpect(status().isOk());      // a repeat
        refund(ride, "refund-key-0002", body).andExpect(status().isCreated());

        assertThat(creditNotes.findAll()).extracting(CreditNote::getCreditNoteNumber)
                .containsExactlyInAnyOrder("CN-000001", "CN-000002");
    }

    @Test
    void aRefundThatDidNotSucceedHasNoCreditNote() throws Exception {
        UUID ride = paidTrip();
        gateway.mode(Mode.DECLINE);

        refund(ride, "refund-key-0001", "{\"amount\":10.00,\"reason\":\"Goodwill\"}").andExpect(status().isCreated());

        assertThat(creditNotes.findAll()).isEmpty();
    }

    @Test
    void aPendingRefundGetsItsCreditNoteOnceItSettles() throws Exception {
        UUID ride = paidTrip();
        gateway.mode(Mode.DOWN);
        String body = "{\"amount\":10.00,\"reason\":\"Goodwill\"}";
        refund(ride, "refund-key-0001", body).andExpect(jsonPath("$.status").value("PENDING"));
        assertThat(creditNotes.findAll()).isEmpty();

        gateway.mode(Mode.APPROVE);
        refund(ride, "refund-key-0001", body).andExpect(jsonPath("$.status").value("SUCCEEDED"));

        assertThat(creditNotes.findAll()).hasSize(1);
    }

    @Test
    void theRiderReadsTheirCreditNotesAndNobodyElseCan() throws Exception {
        UUID ride = paidTrip();
        refund(ride, "refund-key-0001", "{\"amount\":21.00,\"reason\":\"Goodwill\"}").andExpect(status().isCreated());

        mvc.perform(get("/bookings/" + ride + "/credit-notes").with(rider(alice))).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].creditNoteNumber").value("CN-000001"))
                .andExpect(jsonPath("$[0].invoiceNumber").value("INV-000001"))
                .andExpect(jsonPath("$[0].total").value(21.00));
        mvc.perform(get("/bookings/" + ride + "/credit-notes").with(rider(UUID.randomUUID()))).andExpect(status().isNotFound());
    }
}
