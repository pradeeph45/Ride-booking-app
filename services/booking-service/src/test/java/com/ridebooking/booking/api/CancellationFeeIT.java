package com.ridebooking.booking.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ridebooking.booking.BookingIntegrationTest;
import com.ridebooking.booking.domain.Payment;
import com.ridebooking.booking.domain.PaymentKind;
import com.ridebooking.booking.domain.PaymentStatus;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

/** A rider who cancels after a driver is committed (and past the grace period) pays the configured fee. */
@TestPropertySource(properties = {
        "ridebooking.cancellation.grace-period=2m",
        "ridebooking.cancellation.fee-matched=30",
        "ridebooking.cancellation.fee-arrived=50"})
class CancellationFeeIT extends BookingIntegrationTest {

    final UUID alice = UUID.randomUUID();
    final UUID dave = UUID.randomUUID();

    private UUID matchedRide() throws Exception {
        UUID ride = bookRide(alice);
        accept(dave, ride).andExpect(status().isOk());
        return ride;
    }

    private void cancel(UUID ride) throws Exception {
        mvc.perform(post("/bookings/" + ride + "/cancel").with(rider(alice))).andExpect(status().isOk());
    }

    @Test
    void cancellingBeforeAnyDriverIsMatchedIsFree() throws Exception {
        UUID ride = bookRide(alice);

        cancel(ride);

        assertThat(payments.findByBookingId(ride)).isEmpty();
        assertThat(bookings.findById(ride).orElseThrow().getCancellationFee()).isNull();
    }

    @Test
    void cancellingWithinTheGracePeriodIsFree() throws Exception {
        UUID ride = matchedRide();
        clock.advance(Duration.ofSeconds(60));

        cancel(ride);

        assertThat(payments.findByBookingId(ride)).isEmpty();
    }

    @Test
    void cancellingAfterTheGracePeriodChargesTheFee() throws Exception {
        UUID ride = matchedRide();
        clock.advance(Duration.ofMinutes(5));

        mvc.perform(get("/bookings/" + ride + "/cancellation-fee").with(rider(alice))).andExpect(status().isOk())
                .andExpect(jsonPath("$.fee").value(30.00)).andExpect(jsonPath("$.free").value(false));
        mvc.perform(post("/bookings/" + ride + "/cancel").with(rider(alice))).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED")).andExpect(jsonPath("$.cancellationFee").value(30.00));

        Payment fee = payments.findByBookingId(ride).orElseThrow();
        assertThat(fee.getKind()).isEqualTo(PaymentKind.CANCELLATION_FEE);
        assertThat(fee.getStatus()).isEqualTo(PaymentStatus.SUCCEEDED);
        assertThat(fee.getAmount()).isEqualByComparingTo("30.00");
        assertThat(invoices.findByBookingId(ride)).isEmpty(); // a fee is not an invoiced trip
    }

    @Test
    void cancellingAfterTheDriverArrivedCostsTheHigherFee() throws Exception {
        UUID ride = matchedRide();
        mvc.perform(post("/bookings/" + ride + "/arrive").with(driver(dave))).andExpect(status().isOk());
        clock.advance(Duration.ofMinutes(5));

        cancel(ride);

        assertThat(payments.findByBookingId(ride).orElseThrow().getAmount()).isEqualByComparingTo("50.00");
    }

    @Test
    void cancellingTwiceChargesOnce() throws Exception {
        UUID ride = matchedRide();
        clock.advance(Duration.ofMinutes(5));

        cancel(ride);
        cancel(ride);

        assertThat(payments.findAll()).hasSize(1);
        assertThat(gateway.distinctCharges()).isEqualTo(1);
    }

    @Test
    void aDeclinedFeeCanBeRetriedByTheRiderAndNeverBlocksTheCancellation() throws Exception {
        UUID ride = matchedRide();
        clock.advance(Duration.ofMinutes(5));
        gateway.mode(com.ridebooking.booking.FakePaymentGateway.Mode.DECLINE);

        cancel(ride); // still cancelled

        assertThat(payments.findByBookingId(ride).orElseThrow().getStatus()).isEqualTo(PaymentStatus.FAILED);
        gateway.mode(com.ridebooking.booking.FakePaymentGateway.Mode.APPROVE);
        mvc.perform(post("/bookings/" + ride + "/payment/retry").with(rider(alice))).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCEEDED")).andExpect(jsonPath("$.kind").value("CANCELLATION_FEE"));
    }
}
