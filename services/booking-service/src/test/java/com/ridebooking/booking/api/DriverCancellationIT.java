package com.ridebooking.booking.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ridebooking.booking.BookingIntegrationTest;
import com.ridebooking.booking.application.matching.MatchingService;
import com.ridebooking.booking.domain.Booking;
import com.ridebooking.booking.domain.BookingStatus;
import com.ridebooking.booking.domain.BookingStatusChange;
import com.ridebooking.booking.domain.OfferStatus;
import com.ridebooking.booking.domain.RideOffer;
import com.ridebooking.booking.domain.ServiceType;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * A driver who gives a ride up: it goes back to matching, the rider is told and never charged, and the driver is not
 * offered it again. Drivers who cancel a lot rank lower. The pickup is MG Road; the fake directory puts d1 about
 * 60 m away, d2 about 600 m and d3 about 2 km.
 */
class DriverCancellationIT extends BookingIntegrationTest {

    @Autowired MatchingService matching;

    final UUID alice = UUID.randomUUID();
    final UUID bob = UUID.randomUUID();
    final UUID d1 = UUID.randomUUID();
    final UUID d2 = UUID.randomUUID();
    final UUID d3 = UUID.randomUUID();

    private void placeCars() {
        directory.place(d1, ServiceType.CAR_MINI, 12.9760, 77.6055);
        directory.place(d2, ServiceType.CAR_MINI, 12.9800, 77.6100);
        directory.place(d3, ServiceType.CAR_MINI, 12.9900, 77.6200);
    }

    /** Books a ride, runs matching and has the nearest driver accept it. */
    private UUID matchedRide(UUID riderId, UUID expectedDriver) throws Exception {
        UUID ride = bookRide(riderId);
        matching.tick();
        accept(expectedDriver, ride).andExpect(status().isOk());
        assertThat(bookings.findById(ride).orElseThrow().getDriverId()).isEqualTo(expectedDriver);
        return ride;
    }

    private Booking reload(UUID ride) {
        return bookings.findById(ride).orElseThrow();
    }

    private List<RideOffer> offersOf(UUID ride) {
        return offers.findByBookingId(ride);
    }

    private OfferStatus offerStatus(UUID ride, UUID driverId) {
        return offersOf(ride).stream().filter(o -> o.getDriverId().equals(driverId)).findFirst().orElseThrow().getStatus();
    }

    private long eventsOfType(String type) {
        return outbox.findAll().stream().filter(e -> e.getPayload().contains("\"type\":\"" + type + "\"")).count();
    }

    // ---- giving a ride up ------------------------------------------------------------------------------

    @Test
    void aDriverGivesUpAMatchedRideAndItGoesBackToWaitingForADriver() throws Exception {
        placeCars();
        UUID ride = matchedRide(alice, d1);

        mvc.perform(post("/bookings/" + ride + "/driver-cancel").with(driver(d1))).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REQUESTED")).andExpect(jsonPath("$.driverId").isEmpty());

        Booking b = reload(ride);
        assertThat(b.getStatus()).isEqualTo(BookingStatus.REQUESTED);
        assertThat(b.getDriverId()).isNull();
        assertThat(offerStatus(ride, d1)).isEqualTo(OfferStatus.RELEASED);
        assertThat(history.findByBookingIdOrderByChangedAtAsc(ride)).extracting(BookingStatusChange::getToStatus)
                .containsExactly(BookingStatus.REQUESTED, BookingStatus.MATCHED, BookingStatus.REQUESTED);
    }

    @Test
    void theRiderIsToldOnceAndNeverCharged() throws Exception {
        placeCars();
        UUID ride = matchedRide(alice, d1);

        mvc.perform(post("/bookings/" + ride + "/driver-cancel").with(driver(d1))).andExpect(status().isOk());

        assertThat(eventsOfType("DRIVER_CANCELLED")).isEqualTo(1);
        assertThat(reload(ride).getCancellationFee()).isNull();
        assertThat(payments.findByBookingId(ride)).isEmpty();
    }

    @Test
    void theRideIsOfferedToADifferentDriverNextAndNeverBackToTheOneWhoCancelled() throws Exception {
        placeCars();
        UUID ride = matchedRide(alice, d1);
        mvc.perform(post("/bookings/" + ride + "/driver-cancel").with(driver(d1))).andExpect(status().isOk());

        matching.tick();

        List<RideOffer> pending = offersOf(ride).stream().filter(o -> o.getStatus() == OfferStatus.PENDING).toList();
        assertThat(pending).singleElement().satisfies(o -> assertThat(o.getDriverId()).isEqualTo(d2)); // d1 is nearest but cancelled
        accept(d2, ride).andExpect(status().isOk());
        assertThat(reload(ride).getDriverId()).isEqualTo(d2);
        assertThat(reload(ride).getStatus()).isEqualTo(BookingStatus.MATCHED);
    }

    @Test
    void anArrivedDriverCanGiveUpToo() throws Exception {
        placeCars();
        UUID ride = matchedRide(alice, d1);
        mvc.perform(post("/bookings/" + ride + "/arrive").with(driver(d1))).andExpect(status().isOk());

        mvc.perform(post("/bookings/" + ride + "/driver-cancel").with(driver(d1))).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REQUESTED"));

        assertThat(reload(ride).getArrivedAt()).isNull();
    }

    @Test
    void repeatingTheCancellationChangesNothingMore() throws Exception {
        placeCars();
        UUID ride = matchedRide(alice, d1);

        mvc.perform(post("/bookings/" + ride + "/driver-cancel").with(driver(d1))).andExpect(status().isOk());
        mvc.perform(post("/bookings/" + ride + "/driver-cancel").with(driver(d1))).andExpect(status().isOk());

        assertThat(history.findByBookingIdOrderByChangedAtAsc(ride)).filteredOn(c -> c.getToStatus() == BookingStatus.REQUESTED
                && c.getFromStatus() == BookingStatus.MATCHED).hasSize(1);
        assertThat(eventsOfType("DRIVER_CANCELLED")).isEqualTo(1);
    }

    @Test
    void aLateRetryOfAcceptCannotPutTheDriverBackOnTheRide() throws Exception {
        placeCars();
        UUID ride = matchedRide(alice, d1);
        RideOffer d1Offer = offersOf(ride).stream().filter(o -> o.getDriverId().equals(d1)).findFirst().orElseThrow();
        mvc.perform(post("/bookings/" + ride + "/driver-cancel").with(driver(d1))).andExpect(status().isOk());

        mvc.perform(post("/offers/" + d1Offer.getId() + "/accept").with(driver(d1))).andExpect(status().is4xxClientError());

        assertThat(reload(ride).getDriverId()).isNull();
        assertThat(reload(ride).getStatus()).isEqualTo(BookingStatus.REQUESTED);
    }

    @Test
    void onceAnotherDriverHasTheRideTheFirstOnesRetryCannotTouchIt() throws Exception {
        placeCars();
        UUID ride = matchedRide(alice, d1);
        mvc.perform(post("/bookings/" + ride + "/driver-cancel").with(driver(d1))).andExpect(status().isOk());
        matching.tick();
        accept(d2, ride).andExpect(status().isOk());

        mvc.perform(post("/bookings/" + ride + "/driver-cancel").with(driver(d1))).andExpect(status().isForbidden());

        assertThat(reload(ride).getDriverId()).isEqualTo(d2);
    }

    @Test
    void thereIsNoGivingUpOnceTheTripHasStarted() throws Exception {
        UUID ride = startedTrip(alice, d1);

        mvc.perform(post("/bookings/" + ride + "/driver-cancel").with(driver(d1))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_STATE"));

        assertThat(reload(ride).getStatus()).isEqualTo(BookingStatus.STARTED);
    }

    @Test
    void onlyTheAssignedDriverCanGiveTheRideUp() throws Exception {
        placeCars();
        UUID ride = matchedRide(alice, d1);

        mvc.perform(post("/bookings/" + ride + "/driver-cancel").with(driver(d2))).andExpect(status().isForbidden());
        mvc.perform(post("/bookings/" + ride + "/driver-cancel").with(rider(alice))).andExpect(status().isForbidden());

        assertThat(reload(ride).getDriverId()).isEqualTo(d1);
    }

    @Test
    void theDriverIsFreeToTakeAnotherRideAfterwards() throws Exception {
        placeCars();
        UUID ride = matchedRide(alice, d1);
        mvc.perform(post("/bookings/" + ride + "/driver-cancel").with(driver(d1))).andExpect(status().isOk());
        UUID other = bookRide(bob);

        accept(d1, other).andExpect(status().isOk());

        assertThat(reload(other).getDriverId()).isEqualTo(d1);
    }

    @Test
    void theRiderCanStillCancelFreelyAfterTheirDriverGaveUp() throws Exception {
        placeCars();
        UUID ride = matchedRide(alice, d1);
        mvc.perform(post("/bookings/" + ride + "/driver-cancel").with(driver(d1))).andExpect(status().isOk());

        mvc.perform(post("/bookings/" + ride + "/cancel").with(rider(alice))).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        assertThat(payments.findByBookingId(ride)).isEmpty();
    }

    // ---- drivers who keep cancelling rank lower --------------------------------------------------------

    @Test
    void aDriverWhoJustCancelledIsOfferedNewRidesAfterABitFartherOne() throws Exception {
        placeCars();
        UUID first = matchedRide(alice, d1);
        mvc.perform(post("/bookings/" + first + "/driver-cancel").with(driver(d1))).andExpect(status().isOk());
        mvc.perform(post("/bookings/" + first + "/cancel").with(rider(alice))).andExpect(status().isOk()); // out of the way

        UUID next = bookRide(bob);
        matching.tick();

        // d1 is the nearest (60 m) but one recent cancellation adds 1 km: d2 (600 m) now comes first
        assertThat(offersOf(next)).singleElement().satisfies(o -> assertThat(o.getDriverId()).isEqualTo(d2));
    }

    @Test
    void oldCancellationsStopCounting() throws Exception {
        placeCars();
        UUID first = matchedRide(alice, d1);
        mvc.perform(post("/bookings/" + first + "/driver-cancel").with(driver(d1))).andExpect(status().isOk());
        mvc.perform(post("/bookings/" + first + "/cancel").with(rider(alice))).andExpect(status().isOk());
        clock.advance(Duration.ofDays(8)); // past the 7-day window

        UUID next = bookRide(bob);
        matching.tick();

        assertThat(offersOf(next)).singleElement().satisfies(o -> assertThat(o.getDriverId()).isEqualTo(d1));
    }
}
