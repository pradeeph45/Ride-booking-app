package com.ridebooking.booking.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.ridebooking.booking.BookingIntegrationTest;
import com.ridebooking.booking.application.matching.MatchingService;
import com.ridebooking.booking.application.notifications.BookingEvent;
import com.ridebooking.booking.application.notifications.BookingEvent.Type;
import com.ridebooking.booking.domain.BookingStatus;
import com.ridebooking.booking.domain.OutboxEvent;
import com.ridebooking.booking.domain.ServiceType;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Notices for scheduled rides, the "still looking" warning, rescheduling, and the notices for shared rides and parcels.
 * Events are read from the outbox, which is written in the same transaction as the change it describes.
 */
class ScheduledRideReliabilityIT extends BookingIntegrationTest {

    @Autowired MatchingService matching;

    final UUID alice = UUID.randomUUID();
    final UUID bob = UUID.randomUUID();
    final UUID dave = UUID.randomUUID();

    static final String TRIP = """
            "pickup":{"lat":12.9756,"lng":77.6050,"address":"MG Road"},
            "drop":{"lat":12.9352,"lng":77.6245,"address":"Koramangala"}""";

    private List<Type> typesFor(UUID booking) {
        return outbox.findAll().stream().sorted(Comparator.comparing(OutboxEvent::getCreatedAt))
                .map(e -> BookingEvent.parse(e.getPayload()).orElseThrow())
                .filter(e -> e.bookingId().equals(booking)).map(BookingEvent::type).toList();
    }

    private UUID schedule(UUID rider, Duration fromNow) throws Exception {
        String body = "{\"serviceType\":\"CAR_MINI\"," + TRIP + ",\"scheduledFor\":\"" + clock.instant().plus(fromNow) + "\"}";
        String json = mvc.perform(post("/bookings").with(rider(rider)).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonPath.read(json, "$.id"));
    }

    private ResultActions reschedule(UUID rider, UUID ride, Instant to) throws Exception {
        return mvc.perform(post("/bookings/" + ride + "/reschedule").with(rider(rider)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"scheduledFor\":\"" + to + "\"}"));
    }

    private BookingStatus statusOf(UUID ride) {
        return bookings.findById(ride).orElseThrow().getStatus();
    }

    // ---- notices

    @Test
    void bookingForLaterIsConfirmedStraightAway() throws Exception {
        UUID ride = schedule(alice, Duration.ofHours(2));

        assertThat(typesFor(ride)).containsExactly(Type.RIDE_SCHEDULED);
    }

    @Test
    void theRiderIsToldOnceWhenTheSearchOpensNotBefore() throws Exception {
        UUID ride = schedule(alice, Duration.ofHours(2));

        clock.advance(Duration.ofMinutes(100)); // 20 minutes before pickup: the search is not open
        matching.tick();
        assertThat(typesFor(ride)).containsExactly(Type.RIDE_SCHEDULED);

        clock.advance(Duration.ofMinutes(11)); // 9 minutes before pickup: open
        matching.tick();
        matching.tick();
        matching.tick();
        assertThat(typesFor(ride)).containsExactly(Type.RIDE_SCHEDULED, Type.SCHEDULED_SEARCH_STARTED); // once, not three times
    }

    @Test
    void theRiderIsWarnedOnceWhenPickupIsCloseAndThereIsStillNoDriver() throws Exception {
        UUID ride = schedule(alice, Duration.ofHours(2));

        clock.advance(Duration.ofMinutes(112)); // 8 minutes before pickup: searching, but not yet "close"
        matching.tick();
        assertThat(typesFor(ride)).doesNotContain(Type.SCHEDULED_STILL_SEARCHING);

        clock.advance(Duration.ofMinutes(4)); // 4 minutes before pickup
        matching.tick();
        matching.tick();
        assertThat(typesFor(ride)).containsExactly(Type.RIDE_SCHEDULED, Type.SCHEDULED_SEARCH_STARTED, Type.SCHEDULED_STILL_SEARCHING);
    }

    @Test
    void noWarningIsSentWhenADriverHasAlreadyAcceptedTheRide() throws Exception {
        directory.place(dave, ServiceType.CAR_MINI, 12.9760, 77.6055);
        UUID ride = schedule(alice, Duration.ofHours(2));
        clock.advance(Duration.ofMinutes(111));
        matching.tick();
        accept(dave, ride).andExpect(status().isOk());

        clock.advance(Duration.ofMinutes(5)); // inside the warning window
        matching.tick();

        assertThat(typesFor(ride)).doesNotContain(Type.SCHEDULED_STILL_SEARCHING);
    }

    @Test
    void aScheduledRideThatFindsNoDriverClosesWithItsOwnMessage() throws Exception {
        UUID ride = schedule(alice, Duration.ofHours(2));

        clock.advance(Duration.ofMinutes(126)); // pickup time + the 5 minute grace
        matching.tick();

        assertThat(statusOf(ride)).isEqualTo(BookingStatus.EXPIRED);
        assertThat(typesFor(ride)).last().isEqualTo(Type.SCHEDULED_NO_DRIVER); // not the plain "no driver found"
        assertThat(typesFor(ride)).doesNotContain(Type.RIDE_EXPIRED);
    }

    // ---- rescheduling

    @Test
    void theRiderCanMoveARideAndTheNoticesStartOverForTheNewTime() throws Exception {
        UUID ride = schedule(alice, Duration.ofHours(2));
        clock.advance(Duration.ofMinutes(112));
        matching.tick();
        assertThat(typesFor(ride)).contains(Type.SCHEDULED_SEARCH_STARTED);
        Instant newTime = clock.instant().plus(Duration.ofHours(3));

        reschedule(alice, ride, newTime).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REQUESTED"));

        var saved = bookings.findById(ride).orElseThrow();
        assertThat(saved.getScheduledFor()).isCloseTo(newTime, org.assertj.core.api.Assertions.within(2, java.time.temporal.ChronoUnit.MICROS));
        assertThat(saved.getSearchStartedAt()).isEqualTo(saved.getScheduledFor().minus(Duration.ofMinutes(10)));
        assertThat(typesFor(ride)).last().isEqualTo(Type.RIDE_RESCHEDULED);

        clock.advance(Duration.ofMinutes(172)); // 8 minutes before the NEW pickup: the search opens for the new time
        matching.tick();
        assertThat(typesFor(ride).stream().filter(t -> t == Type.SCHEDULED_SEARCH_STARTED).count()).isEqualTo(2);
    }

    @Test
    void aRescheduledRideIsNotOfferedToDriversBeforeTheNewSearchStart() throws Exception {
        directory.place(dave, ServiceType.CAR_MINI, 12.9760, 77.6055);
        UUID ride = schedule(alice, Duration.ofHours(2));
        clock.advance(Duration.ofMinutes(111));
        assertThat(matching.tick()).isEqualTo(1); // an offer is out to dave

        reschedule(alice, ride, clock.instant().plus(Duration.ofHours(3))).andExpect(status().isOk());

        assertThat(pendingOffers()).isZero(); // the old offer was withdrawn
        assertThat(matching.tick()).isZero();
    }

    @Test
    void anInvalidNewTimeIsRefusedAndNothingChanges() throws Exception {
        UUID ride = schedule(alice, Duration.ofHours(2));
        Instant before = bookings.findById(ride).orElseThrow().getScheduledFor();

        reschedule(alice, ride, clock.instant().plus(Duration.ofMinutes(5))).andExpect(status().isBadRequest());
        reschedule(alice, ride, clock.instant().plus(Duration.ofDays(40))).andExpect(status().isBadRequest());

        assertThat(bookings.findById(ride).orElseThrow().getScheduledFor()).isEqualTo(before);
    }

    @Test
    void onlyTheOwnerCanRescheduleAndAnOrdinaryOrMatchedRideCannotBe() throws Exception {
        UUID ride = schedule(alice, Duration.ofHours(2));
        Instant to = clock.instant().plus(Duration.ofHours(3));

        reschedule(bob, ride, to).andExpect(status().isNotFound()); // someone else's ride looks like a missing one

        UUID ordinary = bookRide(alice);
        reschedule(alice, ordinary, to).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("RESCHEDULE_NOT_ALLOWED"));

        directory.place(dave, ServiceType.CAR_MINI, 12.9760, 77.6055);
        clock.advance(Duration.ofMinutes(111));
        accept(dave, ride).andExpect(status().isOk());
        reschedule(alice, ride, clock.instant().plus(Duration.ofHours(3)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("RESCHEDULE_NOT_ALLOWED"));
    }

    // ---- shared rides and parcels

    @Test
    void ridersAlreadyInASharedCarAreToldWhenAnotherJoinsButOnlyOnce() throws Exception {
        directory.place(dave, ServiceType.CAR_MINI, 12.9760, 77.6055);
        UUID first = UUID.fromString(JsonPath.read(mvc.perform(post("/bookings").with(rider(alice)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"serviceType\":\"CAR_MINI\"," + TRIP + ",\"pool\":true}")).andReturn().getResponse().getContentAsString(), "$.id"));
        matching.tick();
        accept(dave, first).andExpect(status().isOk());
        assertThat(typesFor(first)).doesNotContain(Type.POOL_RIDER_JOINED); // nobody else is in the car yet

        UUID second = UUID.fromString(JsonPath.read(mvc.perform(post("/bookings").with(rider(bob)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"serviceType\":\"CAR_MINI\"," + TRIP + ",\"pool\":true}")).andReturn().getResponse().getContentAsString(), "$.id"));
        matching.tick();
        accept(dave, second).andExpect(status().isOk());
        accept(dave, second).andExpect(status().isOk()); // a retry of the same accept

        assertThat(typesFor(first).stream().filter(t -> t == Type.POOL_RIDER_JOINED).count()).isEqualTo(1);
        assertThat(typesFor(second)).doesNotContain(Type.POOL_RIDER_JOINED); // the newcomer is told "driver on the way", not this
    }

    @Test
    void aParcelHasItsOwnPickedUpAndDeliveredMessages() throws Exception {
        String body = "{\"serviceType\":\"AUTO\"," + TRIP + ",\"parcel\":{\"senderName\":\"Asha\",\"senderPhone\":\"+919800000001\","
                + "\"receiverName\":\"Ravi\",\"receiverPhone\":\"+919800000002\",\"size\":\"SMALL\",\"weightKg\":1,\"description\":\"Keys\"}}";
        String json = mvc.perform(post("/bookings").with(rider(alice)).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        UUID parcel = UUID.fromString(JsonPath.read(json, "$.id"));
        String code = JsonPath.read(mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/bookings/" + parcel)
                .with(rider(alice))).andReturn().getResponse().getContentAsString(), "$.parcel.deliveryCode");
        accept(dave, parcel).andExpect(status().isOk());
        mvc.perform(post("/bookings/" + parcel + "/arrive").with(driver(dave))).andExpect(status().isOk());
        mvc.perform(post("/bookings/" + parcel + "/start").with(driver(dave))).andExpect(status().isOk());
        mvc.perform(post("/bookings/" + parcel + "/complete").with(driver(dave)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"deliveryCode\":\"" + code + "\"}")).andExpect(status().isOk());

        List<Type> types = typesFor(parcel);
        assertThat(types).contains(Type.PARCEL_PICKED_UP, Type.PARCEL_DELIVERED);
        assertThat(types).doesNotContain(Type.TRIP_STARTED, Type.TRIP_COMPLETED);
    }
}
