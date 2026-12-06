package com.ridebooking.booking.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.ridebooking.booking.BookingIntegrationTest;
import com.ridebooking.booking.application.matching.MatchingService;
import com.ridebooking.booking.domain.BookingStatus;
import com.ridebooking.booking.domain.ServiceType;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

/** Rides booked for later: validation, when matching starts, when "no driver found" applies, and cancelling. */
class ScheduledRideIT extends BookingIntegrationTest {

    @Autowired MatchingService matching;

    final UUID alice = UUID.randomUUID();
    final UUID dave = UUID.randomUUID();

    private ResultActions bookFor(UUID rider, Instant pickupAt, String idempotencyKey) throws Exception {
        String body = """
                {"serviceType":"CAR_MINI",
                 "pickup":{"lat":12.9756,"lng":77.6050,"address":"MG Road"},
                 "drop":{"lat":12.9352,"lng":77.6245,"address":"Koramangala"},
                 "scheduledFor":"%s"}""".formatted(pickupAt);
        var req = post("/bookings").with(rider(rider)).contentType(MediaType.APPLICATION_JSON).content(body);
        if (idempotencyKey != null) {
            req = req.header("Idempotency-Key", idempotencyKey);
        }
        return mvc.perform(req);
    }

    private UUID idOf(ResultActions result) throws Exception {
        return UUID.fromString(JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.id"));
    }

    private BookingStatus statusOf(UUID ride) {
        return bookings.findById(ride).orElseThrow().getStatus();
    }

    @Test
    void aScheduledRideIsStoredWithItsPickupTimeAndShowsInHistory() throws Exception {
        Instant pickupAt = clock.instant().plus(Duration.ofHours(2));

        ResultActions created = bookFor(alice, pickupAt, null).andExpect(status().isCreated());
        UUID ride = idOf(created);

        created.andExpect(jsonPath("$.status").value("REQUESTED")).andExpect(jsonPath("$.scheduledFor").exists());
        var saved = bookings.findById(ride).orElseThrow();
        assertThat(saved.getScheduledFor()).isCloseTo(pickupAt, org.assertj.core.api.Assertions.within(2, java.time.temporal.ChronoUnit.MICROS)); // MySQL rounds to microseconds
        assertThat(saved.getSearchStartedAt()).isEqualTo(saved.getScheduledFor().minus(Duration.ofMinutes(10)));
    }

    @Test
    void timesThatAreTooSoonOrTooFarAreRefused() throws Exception {
        bookFor(alice, clock.instant().plus(Duration.ofMinutes(5)), null).andExpect(status().isBadRequest());
        bookFor(alice, clock.instant().minus(Duration.ofHours(1)), null).andExpect(status().isBadRequest());
        bookFor(alice, clock.instant().plus(Duration.ofDays(31)), null).andExpect(status().isBadRequest());
        assertThat(bookings.count()).isZero();
    }

    @Test
    void matchingLeavesAScheduledRideAloneUntilTheLeadTime() throws Exception {
        directory.place(dave, ServiceType.CAR_MINI, 12.9760, 77.6055);
        UUID ride = idOf(bookFor(alice, clock.instant().plus(Duration.ofHours(2)), null).andExpect(status().isCreated()));

        assertThat(matching.tick()).isZero(); // booked just now, but the driver search has not opened
        clock.advance(Duration.ofMinutes(100)); // 20 minutes before pickup
        assertThat(matching.tick()).isZero();
        clock.advance(Duration.ofMinutes(11)); // 9 minutes before pickup: the search is open
        assertThat(matching.tick()).isEqualTo(1);
        assertThat(offers.findByBookingId(ride)).hasSize(1);
    }

    @Test
    void aScheduledRideKeepsSearchingPastTheOrdinaryTimeoutAndClosesOnlyAfterItsPickupTime() throws Exception {
        UUID ride = idOf(bookFor(alice, clock.instant().plus(Duration.ofHours(2)), null).andExpect(status().isCreated()));

        clock.advance(Duration.ofMinutes(105)); // booked 105 minutes ago, search not open yet
        matching.tick();
        assertThat(statusOf(ride)).isEqualTo(BookingStatus.REQUESTED); // would be EXPIRED if it counted from creation

        clock.advance(Duration.ofMinutes(12)); // +117: the search opened at +110, an ordinary ride would have closed at +113
        matching.tick();
        assertThat(statusOf(ride)).isEqualTo(BookingStatus.REQUESTED);

        clock.advance(Duration.ofMinutes(6)); // +123: past the pickup time (+120) but inside the 5 minute grace
        matching.tick();
        assertThat(statusOf(ride)).isEqualTo(BookingStatus.REQUESTED);

        clock.advance(Duration.ofMinutes(3)); // +126: the grace is over
        matching.tick();
        assertThat(statusOf(ride)).isEqualTo(BookingStatus.EXPIRED);
    }

    @Test
    void anOrdinaryRideStillExpiresFromItsCreationTime() throws Exception {
        UUID ride = bookRide(alice);

        clock.advance(Duration.ofMinutes(3).plusSeconds(1));
        matching.tick();

        assertThat(statusOf(ride)).isEqualTo(BookingStatus.EXPIRED);
    }

    @Test
    void cancellingAScheduledRideBeforeAnyDriverIsFree() throws Exception {
        UUID ride = idOf(bookFor(alice, clock.instant().plus(Duration.ofHours(2)), null).andExpect(status().isCreated()));

        mvc.perform(post("/bookings/" + ride + "/cancel").with(rider(alice)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.cancellationFee").doesNotExist());
    }

    @Test
    void reusingAKeyForADifferentPickupTimeIsRefusedButAnExactRetryReturnsTheSameBooking() throws Exception {
        Instant pickupAt = clock.instant().plus(Duration.ofHours(2));
        UUID first = idOf(bookFor(alice, pickupAt, "sched-key-0001").andExpect(status().isCreated()));

        UUID again = idOf(bookFor(alice, pickupAt, "sched-key-0001").andExpect(status().isOk()));
        bookFor(alice, pickupAt.plus(Duration.ofHours(1)), "sched-key-0001").andExpect(status().is4xxClientError());

        assertThat(again).isEqualTo(first);
        assertThat(bookings.count()).isEqualTo(1);
    }
}
