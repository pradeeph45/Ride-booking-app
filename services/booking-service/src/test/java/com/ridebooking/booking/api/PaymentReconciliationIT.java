package com.ridebooking.booking.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ridebooking.booking.BookingIntegrationTest;
import com.ridebooking.booking.FakePaymentGateway.Mode;
import com.ridebooking.booking.application.payments.PaymentReconciler;
import com.ridebooking.booking.domain.Payment;
import com.ridebooking.booking.domain.PaymentStatus;
import com.ridebooking.booking.domain.RefundStatus;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;

/** Payments and refunds left PENDING by a provider outage are finished later, exactly once; admins can see and nudge them. */
@TestPropertySource(properties = {"ridebooking.payments.reconcile.min-age=2m", "ridebooking.payments.reconcile.max-payment-attempts=2"})
class PaymentReconciliationIT extends BookingIntegrationTest {

    @Autowired PaymentReconciler reconciler;

    final UUID alice = UUID.randomUUID();
    final UUID dave = UUID.randomUUID();
    final UUID admin = UUID.randomUUID();

    private UUID completedTrip() throws Exception {
        UUID ride = startedTrip(alice, dave);
        mvc.perform(post("/bookings/" + ride + "/complete").with(driver(dave))).andExpect(status().isOk());
        return ride;
    }

    private Payment payment(UUID ride) {
        return payments.findByBookingId(ride).orElseThrow();
    }

    @Test
    void aPaymentLeftPendingByAnOutageIsChargedOnceItIsOldEnough() throws Exception {
        gateway.mode(Mode.DOWN);
        UUID ride = completedTrip();
        assertThat(payment(ride).getStatus()).isEqualTo(PaymentStatus.PENDING);
        gateway.mode(Mode.APPROVE);

        assertThat(reconciler.runOnce().paymentsSettled()).isZero();          // too fresh: could still be in flight
        assertThat(payment(ride).getStatus()).isEqualTo(PaymentStatus.PENDING);

        clock.advance(Duration.ofMinutes(3));
        assertThat(reconciler.runOnce().paymentsSettled()).isEqualTo(1);

        assertThat(payment(ride).getStatus()).isEqualTo(PaymentStatus.SUCCEEDED);
        assertThat(invoices.findByBookingId(ride)).isPresent();
        assertThat(gateway.distinctCharges()).isEqualTo(1);
    }

    @Test
    void runningItAgainDoesNotChargeAgain() throws Exception {
        gateway.mode(Mode.DOWN);
        UUID ride = completedTrip();
        gateway.mode(Mode.APPROVE);
        clock.advance(Duration.ofMinutes(3));

        reconciler.runOnce();
        PaymentReconciler.Result second = reconciler.runOnce();

        assertThat(second.paymentsSettled()).isZero();
        assertThat(gateway.distinctCharges()).isEqualTo(1);
        assertThat(payments.findAll()).hasSize(1);
        assertThat(invoices.findByBookingId(ride)).isPresent();
    }

    @Test
    void aDeclinedPaymentIsLeftForTheRider() throws Exception {
        gateway.mode(Mode.DECLINE);
        UUID ride = completedTrip();
        gateway.mode(Mode.APPROVE);
        clock.advance(Duration.ofMinutes(3));

        reconciler.runOnce();

        assertThat(payment(ride).getStatus()).isEqualTo(PaymentStatus.FAILED);
    }

    @Test
    void aStillDownProviderLeavesItPendingAndAPaymentStopsBeingRetriedAfterTheLimit() throws Exception {
        gateway.mode(Mode.DOWN);
        UUID ride = completedTrip();                                   // attempt 1
        clock.advance(Duration.ofMinutes(3));

        assertThat(reconciler.runOnce().paymentsStillPending()).isEqualTo(1); // attempt 2 (the limit)
        clock.advance(Duration.ofMinutes(3));
        gateway.mode(Mode.APPROVE);

        assertThat(reconciler.runOnce()).isEqualTo(new PaymentReconciler.Result(0, 0, 0, 0)); // left for a person
        assertThat(payment(ride).getStatus()).isEqualTo(PaymentStatus.PENDING);
        assertThat(payment(ride).getAttempts()).isEqualTo(2);
    }

    @Test
    void aRefundLeftPendingByAnOutageIsFinishedOnce() throws Exception {
        UUID ride = completedTrip();
        gateway.mode(Mode.DOWN);
        mvc.perform(post("/bookings/" + ride + "/refunds").with(admin(admin)).header("Idempotency-Key", "refund-key-0001")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"amount\":20.00,\"reason\":\"Goodwill\"}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("PENDING"));
        gateway.mode(Mode.APPROVE);
        clock.advance(Duration.ofMinutes(3));

        assertThat(reconciler.runOnce().refundsSettled()).isEqualTo(1);
        assertThat(reconciler.runOnce().refundsSettled()).isZero();

        assertThat(refunds.findAll()).singleElement().satisfies(r -> assertThat(r.getStatus()).isEqualTo(RefundStatus.SUCCEEDED));
        assertThat(gateway.distinctRefunds()).isEqualTo(1);
        assertThat(payment(ride).getRefundedAmount()).isEqualByComparingTo("20.00");
    }

    // ---- admin endpoints ----------------------------------------------------------------------------------

    @Test
    void anAdminListsPaymentsAndRefundsAndCanRunTheCheckNow() throws Exception {
        gateway.mode(Mode.DOWN);
        completedTrip();
        gateway.mode(Mode.APPROVE);
        clock.advance(Duration.ofMinutes(3));

        mvc.perform(get("/admin/payments").param("status", "PENDING").with(admin(admin))).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].status").value("PENDING"))
                .andExpect(jsonPath("$[0].riderId").value(alice.toString()));
        mvc.perform(post("/admin/reconcile").with(admin(admin))).andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentsSettled").value(1));
        mvc.perform(get("/admin/payments").param("status", "PENDING").with(admin(admin))).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/admin/refunds").with(admin(admin))).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void ridersAndDriversCannotUseTheAdminEndpoints() throws Exception {
        mvc.perform(get("/admin/payments").with(rider(alice))).andExpect(status().isForbidden());
        mvc.perform(get("/admin/refunds").with(driver(dave))).andExpect(status().isForbidden());
        mvc.perform(post("/admin/reconcile").with(rider(alice))).andExpect(status().isForbidden());
        mvc.perform(get("/admin/payments")).andExpect(status().isUnauthorized());
    }
}
