package com.ridebooking.booking.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ridebooking.booking.BookingIntegrationTest;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** What a driver earns, and cashing out: commission, a trip paid once, the minimum, and who can see what. */
class DriverEarningsIT extends BookingIntegrationTest {

    final UUID dave = UUID.randomUUID();
    final UUID erin = UUID.randomUUID();

    /** A trip that dave drives to completion. Returns its booking id. */
    private UUID completedTrip(UUID driverId) throws Exception {
        UUID trip = startedTrip(UUID.randomUUID(), driverId);
        mvc.perform(post("/bookings/" + trip + "/complete").with(driver(driverId))).andExpect(status().isOk());
        return trip;
    }

    private BigDecimal fareOf(UUID trip) {
        return jdbc.queryForObject("SELECT final_fare FROM bookings WHERE id = ?", BigDecimal.class, (Object) uuidBytes(trip));
    }

    private static byte[] uuidBytes(UUID id) {
        java.nio.ByteBuffer b = java.nio.ByteBuffer.allocate(16);
        b.putLong(id.getMostSignificantBits()).putLong(id.getLeastSignificantBits());
        return b.array();
    }

    /** Makes the trip's fare, and the amount the rider was charged for it, exactly this. */
    private void setFare(UUID trip, String fare) {
        jdbc.update("UPDATE bookings SET final_fare = ? WHERE id = ?", new BigDecimal(fare), uuidBytes(trip));
        jdbc.update("UPDATE payments SET amount = ? WHERE booking_id = ?", new BigDecimal(fare), uuidBytes(trip));
    }

    private String paymentStatusOf(UUID trip) {
        return jdbc.queryForObject("SELECT status FROM payments WHERE booking_id = ?", String.class, (Object) uuidBytes(trip));
    }

    @Test
    void theSummaryShowsFareLessTwentyPercentCommissionForTheDriversOwnTrips() throws Exception {
        UUID a = completedTrip(dave);
        UUID b = completedTrip(dave);
        completedTrip(erin); // someone else's trip never counts
        BigDecimal gross = fareOf(a).add(fareOf(b));
        BigDecimal commission = gross.multiply(new BigDecimal("0.20")).setScale(2, java.math.RoundingMode.HALF_UP);

        mvc.perform(get("/driver/earnings").with(driver(dave)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total.trips").value(2))
                .andExpect(jsonPath("$.total.gross").value(gross.doubleValue()))
                .andExpect(jsonPath("$.total.commission").value(commission.doubleValue()))
                .andExpect(jsonPath("$.total.net").value(gross.subtract(commission).doubleValue()))
                .andExpect(jsonPath("$.unpaid.trips").value(2))
                .andExpect(jsonPath("$.days.length()").value(7))
                .andExpect(jsonPath("$.days[6].totals.trips").value(2)); // today is the last day
    }

    @Test
    void aTripIsPaidOutOnceAndAskingAgainIsRefused() throws Exception {
        UUID a = completedTrip(dave);
        setFare(a, "400.00");

        mvc.perform(post("/driver/payouts").with(driver(dave)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.trips").value(1))
                .andExpect(jsonPath("$.gross").value(400.00))
                .andExpect(jsonPath("$.commission").value(80.00))
                .andExpect(jsonPath("$.net").value(320.00))
                .andExpect(jsonPath("$.status").value("REQUESTED"));

        mvc.perform(post("/driver/payouts").with(driver(dave)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PAYOUT_NOT_ALLOWED"));

        mvc.perform(get("/driver/earnings").with(driver(dave)))
                .andExpect(jsonPath("$.unpaid.trips").value(0))
                .andExpect(jsonPath("$.total.trips").value(1)); // still earned, just no longer waiting
        mvc.perform(get("/driver/payouts").with(driver(dave)))
                .andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    void aLaterTripFormsTheNextPayoutOnItsOwn() throws Exception {
        setFare(completedTrip(dave), "400.00");
        mvc.perform(post("/driver/payouts").with(driver(dave))).andExpect(status().isCreated());

        setFare(completedTrip(dave), "250.00");
        mvc.perform(post("/driver/payouts").with(driver(dave)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.trips").value(1))
                .andExpect(jsonPath("$.net").value(200.00));
    }

    @Test
    void belowTheMinimumNothingIsPaidAndTheTripsStayUnpaid() throws Exception {
        setFare(completedTrip(dave), "50.00"); // net 40.00, minimum is 100.00

        mvc.perform(post("/driver/payouts").with(driver(dave)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PAYOUT_NOT_ALLOWED"));

        mvc.perform(get("/driver/earnings").with(driver(dave)))
                .andExpect(jsonPath("$.unpaid.trips").value(1));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM driver_payouts", Integer.class)).isZero();
    }

    @Test
    void aTripWhoseChargeWasDeclinedEarnsNothingUntilTheRiderPays() throws Exception {
        gateway.mode(com.ridebooking.booking.FakePaymentGateway.Mode.DECLINE);
        UUID unpaid = completedTrip(dave);
        gateway.mode(com.ridebooking.booking.FakePaymentGateway.Mode.APPROVE);
        assertThat(paymentStatusOf(unpaid)).isEqualTo("FAILED");
        jdbc.update("UPDATE payments SET amount = 500.00 WHERE booking_id = ?", (Object) uuidBytes(unpaid));

        mvc.perform(get("/driver/earnings").with(driver(dave)))
                .andExpect(jsonPath("$.total.trips").value(0))
                .andExpect(jsonPath("$.unpaid.trips").value(0))
                .andExpect(jsonPath("$.awaitingPayment").value(1));
        mvc.perform(post("/driver/payouts").with(driver(dave))).andExpect(status().isConflict());

        jdbc.update("UPDATE payments SET status = 'SUCCEEDED' WHERE booking_id = ?", (Object) uuidBytes(unpaid)); // the rider paid
        mvc.perform(post("/driver/payouts").with(driver(dave)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.gross").value(500.00));
    }

    @Test
    void aRefundedTripEarnsOnlyWhatTheRiderKept() throws Exception {
        UUID a = completedTrip(dave);
        UUID b = completedTrip(dave);
        setFare(a, "400.00");
        setFare(b, "300.00");
        jdbc.update("UPDATE payments SET refunded_amount = 100.00 WHERE booking_id = ?", (Object) uuidBytes(a)); // part refund
        jdbc.update("UPDATE payments SET refunded_amount = 300.00 WHERE booking_id = ?", (Object) uuidBytes(b)); // full refund

        mvc.perform(post("/driver/payouts").with(driver(dave)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.trips").value(1))      // the fully refunded trip is not counted
                .andExpect(jsonPath("$.gross").value(300.00)) // 400 charged less 100 refunded
                .andExpect(jsonPath("$.net").value(240.00));
    }

    @Test
    void aDriverWithNoTripsHasZeroEarningsAndCannotCashOut() throws Exception {
        mvc.perform(get("/driver/earnings").with(driver(dave)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total.trips").value(0))
                .andExpect(jsonPath("$.total.net").value(0.0));
        mvc.perform(post("/driver/payouts").with(driver(dave))).andExpect(status().isConflict());
    }

    @Test
    void driversOnlyAndTheWindowIsLimited() throws Exception {
        mvc.perform(get("/driver/earnings").with(rider(UUID.randomUUID()))).andExpect(status().isForbidden());
        mvc.perform(post("/driver/payouts").with(rider(UUID.randomUUID()))).andExpect(status().isForbidden());
        mvc.perform(get("/driver/earnings")).andExpect(status().isUnauthorized());

        for (String days : List.of("0", "91", "-3")) {
            mvc.perform(get("/driver/earnings?days=" + days).with(driver(dave))).andExpect(status().isBadRequest());
        }
    }

    @Test
    void oneDriversPayoutIsNotVisibleToAnother() throws Exception {
        setFare(completedTrip(dave), "400.00");
        mvc.perform(post("/driver/payouts").with(driver(dave))).andExpect(status().isCreated());

        mvc.perform(get("/driver/payouts").with(driver(erin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }
}
