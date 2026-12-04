package com.ridebooking.booking.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ridebooking.booking.BookingIntegrationTest;
import com.ridebooking.booking.FakePaymentGateway.Mode;
import com.ridebooking.booking.domain.Booking;
import com.ridebooking.booking.domain.BookingStatus;
import com.ridebooking.booking.domain.Payment;
import com.ridebooking.booking.domain.PaymentKind;
import com.ridebooking.booking.domain.PaymentStatus;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

/** A driver who waited the full time at the pickup can close the ride as a rider no-show, and the fee is charged. */
@TestPropertySource(properties = {
        "ridebooking.cancellation.no-show-wait=5m",
        "ridebooking.cancellation.fee-no-show=25"})
class NoShowIT extends BookingIntegrationTest {

    final UUID alice = UUID.randomUUID();
    final UUID dave = UUID.randomUUID();
    final UUID erin = UUID.randomUUID();

    private UUID arrivedRide() throws Exception {
        UUID ride = bookRide(alice);
        accept(dave, ride).andExpect(status().isOk());
        mvc.perform(post("/bookings/" + ride + "/arrive").with(driver(dave))).andExpect(status().isOk());
        return ride;
    }

    private Booking reload(UUID ride) {
        return bookings.findById(ride).orElseThrow();
    }

    @Test
    void closingTheRideBeforeTheWaitIsOverIsRefused() throws Exception {
        UUID ride = arrivedRide();
        clock.advance(Duration.ofMinutes(4));

        mvc.perform(post("/bookings/" + ride + "/no-show").with(driver(dave))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("NO_SHOW_TOO_EARLY"));

        assertThat(reload(ride).getStatus()).isEqualTo(BookingStatus.ARRIVED);
        assertThat(payments.findByBookingId(ride)).isEmpty();
    }

    @Test
    void afterTheWaitTheRideIsClosedAndTheFeeIsCharged() throws Exception {
        UUID ride = arrivedRide();
        clock.advance(Duration.ofMinutes(6));

        mvc.perform(post("/bookings/" + ride + "/no-show").with(driver(dave))).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("NO_SHOW")).andExpect(jsonPath("$.cancellationFee").value(25.00));

        Payment fee = payments.findByBookingId(ride).orElseThrow();
        assertThat(fee.getKind()).isEqualTo(PaymentKind.CANCELLATION_FEE);
        assertThat(fee.getStatus()).isEqualTo(PaymentStatus.SUCCEEDED);
        assertThat(fee.getAmount()).isEqualByComparingTo("25.00");
        assertThat(invoices.findByBookingId(ride)).as("a fee is not an invoiced trip").isEmpty();
    }

    @Test
    void theRiderIsToldAboutTheNoShow() throws Exception {
        UUID ride = arrivedRide();
        clock.advance(Duration.ofMinutes(6));

        mvc.perform(post("/bookings/" + ride + "/no-show").with(driver(dave))).andExpect(status().isOk());

        assertThat(outbox.findAll()).filteredOn(e -> e.getPayload().contains("RIDE_NO_SHOW")).hasSize(1);
    }

    @Test
    void repeatingItClosesAndChargesOnlyOnce() throws Exception {
        UUID ride = arrivedRide();
        clock.advance(Duration.ofMinutes(6));

        mvc.perform(post("/bookings/" + ride + "/no-show").with(driver(dave))).andExpect(status().isOk());
        mvc.perform(post("/bookings/" + ride + "/no-show").with(driver(dave))).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("NO_SHOW"));

        assertThat(payments.findAll()).hasSize(1);
        assertThat(gateway.distinctCharges()).isEqualTo(1);
        assertThat(outbox.findAll()).filteredOn(e -> e.getPayload().contains("RIDE_NO_SHOW")).hasSize(1);
    }

    @Test
    void thereIsNoNoShowBeforeTheDriverHasArrived() throws Exception {
        UUID ride = bookRide(alice);
        accept(dave, ride).andExpect(status().isOk());
        clock.advance(Duration.ofMinutes(30));

        mvc.perform(post("/bookings/" + ride + "/no-show").with(driver(dave))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_STATE"));
    }

    @Test
    void onlyTheAssignedDriverCanDoIt() throws Exception {
        UUID ride = arrivedRide();
        clock.advance(Duration.ofMinutes(6));

        // another driver's trip looks like a missing one, as with arrive/start/complete
        mvc.perform(post("/bookings/" + ride + "/no-show").with(driver(erin))).andExpect(status().isNotFound());
        mvc.perform(post("/bookings/" + ride + "/no-show").with(rider(alice))).andExpect(status().isForbidden());

        assertThat(reload(ride).getStatus()).isEqualTo(BookingStatus.ARRIVED);
    }

    @Test
    void aRideClosedAsANoShowCannotBeCancelledByTheRiderAfterwards() throws Exception {
        UUID ride = arrivedRide();
        clock.advance(Duration.ofMinutes(6));
        mvc.perform(post("/bookings/" + ride + "/no-show").with(driver(dave))).andExpect(status().isOk());

        mvc.perform(post("/bookings/" + ride + "/cancel").with(rider(alice))).andExpect(status().isConflict());
    }

    @Test
    void aDeclinedNoShowFeeNeverReopensTheRideAndTheRiderCanPayLater() throws Exception {
        UUID ride = arrivedRide();
        clock.advance(Duration.ofMinutes(6));
        gateway.mode(Mode.DECLINE);

        mvc.perform(post("/bookings/" + ride + "/no-show").with(driver(dave))).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("NO_SHOW"));
        assertThat(payments.findByBookingId(ride).orElseThrow().getStatus()).isEqualTo(PaymentStatus.FAILED);

        gateway.mode(Mode.APPROVE);
        mvc.perform(post("/bookings/" + ride + "/payment/retry").with(rider(alice))).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCEEDED")).andExpect(jsonPath("$.kind").value("CANCELLATION_FEE"));
        assertThat(reload(ride).getStatus()).isEqualTo(BookingStatus.NO_SHOW);
    }
}
