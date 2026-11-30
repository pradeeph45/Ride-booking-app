package com.ridebooking.booking.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.ridebooking.booking.BookingIntegrationTest;
import com.ridebooking.booking.FakePaymentGateway.Mode;
import com.ridebooking.booking.application.notifications.BookingEvent;
import com.ridebooking.booking.application.notifications.BookingEvent.Type;
import com.ridebooking.booking.application.notifications.NotificationIngest;
import com.ridebooking.booking.domain.OutboxEvent;
import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import com.ridebooking.booking.application.BookingService;

/**
 * The outbox is written together with every change, the consumer turns events into inbox entries without
 * duplicates, and people see only their own inbox. Kafka itself is covered in NotificationKafkaIT; here the
 * consumer is fed the outbox payloads directly, which is exactly what Kafka would hand it.
 */
class NotificationIT extends BookingIntegrationTest {

    @Autowired NotificationIngest ingest;
    @Autowired BookingService bookingService;

    final UUID alice = UUID.randomUUID();
    final UUID bob = UUID.randomUUID();
    final UUID dave = UUID.randomUUID();

    private List<OutboxEvent> events() {
        return outbox.findAll().stream().sorted(Comparator.comparing(OutboxEvent::getCreatedAt)).toList();
    }

    private List<Type> types() {
        return events().stream().map(e -> BookingEvent.parse(e.getPayload()).orElseThrow().type()).toList();
    }

    /** What the Kafka consumer would do with every event, in order. */
    private void deliverAll() {
        events().forEach(e -> ingest.handle(e.getPayload()));
    }

    private UUID completedTrip(UUID rider, UUID driverId) throws Exception {
        UUID ride = startedTrip(rider, driverId);
        mvc.perform(post("/bookings/" + ride + "/complete").with(driver(driverId))).andExpect(status().isOk());
        return ride;
    }

    // ---- the outbox ------------------------------------------------------------------------------------

    @Test
    void aWholeTripLeavesTheRightEventsInOrder() throws Exception {
        completedTrip(alice, dave);

        assertThat(types()).containsExactly(Type.RIDE_MATCHED, Type.DRIVER_ARRIVED, Type.TRIP_STARTED,
                Type.TRIP_COMPLETED, Type.PAYMENT_SUCCEEDED);
    }

    @Test
    void theEventsAreKeyedByBookingAndCarryTheBookingTopic() throws Exception {
        UUID ride = completedTrip(alice, dave);

        assertThat(events()).allSatisfy(e -> {
            assertThat(e.getEventKey()).isEqualTo(ride.toString());
            assertThat(e.getTopic()).isEqualTo("booking-events");
            assertThat(e.getPublishedAt()).isNull();                   // nothing has relayed them (no Kafka in this test)
        });
    }

    @Test
    void theCompletionEventCarriesTheFinalFareAndThePaymentEventTheInvoice() throws Exception {
        completedTrip(alice, dave);

        BookingEvent completed = events().stream().map(e -> BookingEvent.parse(e.getPayload()).orElseThrow())
                .filter(e -> e.type() == Type.TRIP_COMPLETED).findFirst().orElseThrow();
        BookingEvent paid = events().stream().map(e -> BookingEvent.parse(e.getPayload()).orElseThrow())
                .filter(e -> e.type() == Type.PAYMENT_SUCCEEDED).findFirst().orElseThrow();
        assertThat(completed.amount()).isNotNull().isPositive();
        assertThat(paid.invoiceNumber()).isEqualTo("INV-000001");
        assertThat(paid.amount()).isEqualByComparingTo(completed.amount());
    }

    @Test
    void theEventsContainNoAddressesOrOtherPersonalDetails() throws Exception {
        completedTrip(alice, dave);

        assertThat(events()).allSatisfy(e -> assertThat(e.getPayload()).doesNotContain("MG Road").doesNotContain("Koramangala").doesNotContain("@"));
    }

    @Test
    void repeatingAStepDoesNotAnnounceItTwice() throws Exception {
        UUID ride = completedTrip(alice, dave);
        mvc.perform(post("/bookings/" + ride + "/complete").with(driver(dave))).andExpect(status().isOk());   // a retry

        assertThat(types().stream().filter(t -> t == Type.TRIP_COMPLETED)).hasSize(1);
        assertThat(types().stream().filter(t -> t == Type.PAYMENT_SUCCEEDED)).hasSize(1);
    }

    @Test
    void aRefusedChangeAnnouncesNothing() throws Exception {
        UUID ride = bookRide(alice);
        accept(dave, ride).andExpect(status().isOk());
        long before = outbox.count();

        mvc.perform(post("/bookings/" + ride + "/start").with(driver(dave))).andExpect(status().isConflict());   // has not arrived yet

        assertThat(outbox.count()).isEqualTo(before);
    }

    @Test
    void aRiderCancellingBeforeAnyDriverIsAssignedRecordsACancellationWithNoDriver() throws Exception {
        UUID ride = bookRide(alice);

        mvc.perform(post("/bookings/" + ride + "/cancel").with(rider(alice))).andExpect(status().isOk());

        assertThat(types()).containsExactly(Type.RIDE_CANCELLED);
        assertThat(BookingEvent.parse(events().get(0).getPayload()).orElseThrow().driverId()).isNull();
    }

    @Test
    void anExpiredRideIsAnnounced() throws Exception {
        UUID ride = bookRide(alice);

        bookingService.expireIfUnmatched(ride, clock.instant().plusSeconds(1));

        assertThat(types()).containsExactly(Type.RIDE_EXPIRED);
    }

    @Test
    void aDeclinedPaymentIsAnnouncedButAnUnreachableProviderIsNot() throws Exception {
        gateway.mode(Mode.DECLINE);
        UUID declined = completedTrip(alice, dave);
        assertThat(types()).endsWith(Type.PAYMENT_FAILED);

        outbox.deleteAll();
        gateway.mode(Mode.DOWN);
        completedTrip(bob, dave);

        assertThat(types()).doesNotContain(Type.PAYMENT_FAILED, Type.PAYMENT_SUCCEEDED);   // outcome unknown: nothing to say yet
        assertThat(declined).isNotNull();
    }

    // ---- the consumer ----------------------------------------------------------------------------------

    @Test
    void theRiderAndTheDriverEachGetTheirOwnMessages() throws Exception {
        completedTrip(alice, dave);

        deliverAll();

        mvc.perform(get("/notifications").with(rider(alice))).andExpect(status().isOk())
                .andExpect(jsonPath("$.unread").value(5))
                .andExpect(jsonPath("$.items.length()").value(5))
                .andExpect(jsonPath("$.items[0].title").value("Payment received"))     // newest first
                .andExpect(jsonPath("$.items[4].title").value("Driver on the way"));
        mvc.perform(get("/notifications").with(driver(dave))).andExpect(status().isOk())
                .andExpect(jsonPath("$.unread").value(1))
                .andExpect(jsonPath("$.items[0].audience").value("DRIVER"));
    }

    @Test
    void theSameEventDeliveredTwiceCreatesOneNotification() throws Exception {
        completedTrip(alice, dave);
        String payload = events().get(0).getPayload();

        assertThat(ingest.handle(payload)).isEqualTo(1);
        assertThat(ingest.handle(payload)).isZero();                  // Kafka redelivered it

        assertThat(notifications.count()).isEqualTo(1);
    }

    @Test
    void aMalformedMessageIsIgnoredAndDoesNotThrow() {
        assertThat(ingest.handle("not json")).isZero();
        assertThat(ingest.handle("{}")).isZero();
        assertThat(notifications.count()).isZero();
    }

    // ---- the inbox API ---------------------------------------------------------------------------------

    @Test
    void markingOneReadLowersTheUnreadCountAndRepeatingIsHarmless() throws Exception {
        completedTrip(alice, dave);
        deliverAll();
        String body = mvc.perform(get("/notifications").with(rider(alice))).andReturn().getResponse().getContentAsString();
        String first = JsonPath.read(body, "$.items[0].id");

        mvc.perform(post("/notifications/" + first + "/read").with(rider(alice))).andExpect(status().isNoContent());
        mvc.perform(post("/notifications/" + first + "/read").with(rider(alice))).andExpect(status().isNoContent());

        mvc.perform(get("/notifications/unread-count").with(rider(alice))).andExpect(jsonPath("$.unread").value(4));
        mvc.perform(get("/notifications").with(rider(alice))).andExpect(jsonPath("$.items[0].read").value(true))
                .andExpect(jsonPath("$.items[1].read").value(false));
    }

    @Test
    void readAllClearsTheBell() throws Exception {
        completedTrip(alice, dave);
        deliverAll();

        mvc.perform(post("/notifications/read-all").with(rider(alice))).andExpect(status().isNoContent());

        mvc.perform(get("/notifications/unread-count").with(rider(alice))).andExpect(jsonPath("$.unread").value(0));
        mvc.perform(get("/notifications/unread-count").with(driver(dave))).andExpect(jsonPath("$.unread").value(1));   // not theirs to clear
    }

    @Test
    void youCannotSeeOrTouchSomeoneElsesNotifications() throws Exception {
        completedTrip(alice, dave);
        deliverAll();
        String body = mvc.perform(get("/notifications").with(rider(alice))).andReturn().getResponse().getContentAsString();
        String aliceFirst = JsonPath.read(body, "$.items[0].id");

        mvc.perform(get("/notifications").with(rider(bob))).andExpect(jsonPath("$.items.length()").value(0));
        mvc.perform(post("/notifications/" + aliceFirst + "/read").with(rider(bob))).andExpect(status().isNotFound());
        mvc.perform(get("/notifications/unread-count").with(rider(alice))).andExpect(jsonPath("$.unread").value(5));   // untouched
    }

    @Test
    void theInboxIsCappedAndTheLimitIsRespected() throws Exception {
        completedTrip(alice, dave);
        deliverAll();

        mvc.perform(get("/notifications?limit=2").with(rider(alice))).andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.unread").value(5));            // the count is for everything, the list is a page
        mvc.perform(get("/notifications?limit=0").with(rider(alice))).andExpect(jsonPath("$.items.length()").value(1));
    }

    @Test
    void theInboxNeedsASignedInUser() throws Exception {
        mvc.perform(get("/notifications")).andExpect(status().isUnauthorized());
    }

    @Test
    void aTripEventWaitingInTheOutboxCanBeReadBackWithinTheTimeOfTheTest() throws Exception {
        completedTrip(alice, dave);

        assertThat(outbox.countByPublishedAtIsNull()).isEqualTo(5);
        assertThat(events().get(4).getCreatedAt()).isAfter(clock.instant().minus(Duration.ofMinutes(5)));
    }
}
