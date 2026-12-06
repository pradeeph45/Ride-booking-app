package com.ridebooking.booking.application.notifications;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ridebooking.booking.application.FareQuote;
import com.ridebooking.booking.application.notifications.BookingEvent.Type;
import com.ridebooking.booking.application.notifications.NotificationFactory.Draft;
import com.ridebooking.booking.domain.Booking;
import com.ridebooking.booking.domain.BookingAccessDeniedException;
import com.ridebooking.booking.domain.Place;
import com.ridebooking.booking.domain.RescheduleNotAllowedException;
import com.ridebooking.booking.domain.ServiceType;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** The messages for scheduled rides, shared cars and parcels, and the rules for moving a scheduled ride. */
class NewFeatureNotificationsTest {

    final UUID rider = UUID.randomUUID();
    final UUID driver = UUID.randomUUID();
    static final Instant NOW = Instant.parse("2026-06-01T10:00:00Z");

    private List<Draft> drafts(Type type, UUID driverId, String amount) {
        return NotificationFactory.draftsFor(new BookingEvent(UUID.randomUUID(), type, UUID.randomUUID(), rider, driverId,
                amount == null ? null : new BigDecimal(amount), "INR", null, NOW));
    }

    @Test
    void everyScheduledRideNoticeGoesToTheRiderOnly() {
        for (Type t : List.of(Type.RIDE_SCHEDULED, Type.SCHEDULED_SEARCH_STARTED, Type.SCHEDULED_STILL_SEARCHING,
                Type.SCHEDULED_NO_DRIVER, Type.RIDE_RESCHEDULED)) {
            List<Draft> d = drafts(t, null, null);

            assertThat(d).as(t.name()).hasSize(1);
            assertThat(d.get(0).userId()).isEqualTo(rider);
            assertThat(d.get(0).audience()).isEqualTo("RIDER");
        }
    }

    @Test
    void theStillLookingWarningTellsTheRiderWhatTheyCanDo() {
        assertThat(drafts(Type.SCHEDULED_STILL_SEARCHING, null, null).get(0).body()).contains("change the pickup time").contains("cancel");
    }

    @Test
    void aParcelDeliveryTellsTheSenderTheFareAndTheDriverToo() {
        List<Draft> d = drafts(Type.PARCEL_DELIVERED, driver, "148.50");

        assertThat(d).extracting(Draft::audience).containsExactly("RIDER", "DRIVER");
        assertThat(d.get(0).body()).contains("₹148.50");
    }

    @Test
    void pickingUpAParcelRemindsTheSenderAboutTheCode() {
        assertThat(drafts(Type.PARCEL_PICKED_UP, driver, null).get(0).body()).contains("delivery code");
    }

    @Test
    void theNewEventTypesSurviveTheTripThroughJson() {
        for (Type t : List.of(Type.RIDE_SCHEDULED, Type.POOL_RIDER_JOINED, Type.PARCEL_DELIVERED, Type.SCHEDULED_NO_DRIVER)) {
            BookingEvent original = new BookingEvent(UUID.randomUUID(), t, UUID.randomUUID(), rider, driver, null, "INR", null, NOW);

            assertThat(BookingEvent.parse(original.toJson())).contains(original);
        }
    }

    // ---- moving a scheduled ride

    private Booking scheduled() {
        FareQuote quote = new FareQuote(ServiceType.CAR_MINI, new BigDecimal("6.40"), 16, new BigDecimal("100.00"), "INR");
        Instant pickup = NOW.plus(Duration.ofHours(2));
        return Booking.request(rider, ServiceType.CAR_MINI, Place.of(12.9756, 77.6050, "A"), Place.of(12.9352, 77.6245, "B"),
                quote, NOW, null, null, pickup, pickup.minus(Duration.ofMinutes(10)));
    }

    @Test
    void reschedulingMovesThePickupAndHoldsMatchingUntilTheNewSearchStart() {
        Booking b = scheduled();
        Instant newPickup = NOW.plus(Duration.ofHours(5));

        b.reschedule(rider, newPickup, newPickup.minus(Duration.ofMinutes(10)), NOW.plusSeconds(60));

        assertThat(b.getScheduledFor()).isEqualTo(newPickup);
        assertThat(b.getSearchStartedAt()).isEqualTo(newPickup.minus(Duration.ofMinutes(10)));
        assertThat(b.getDispatchAfter()).isEqualTo(b.getSearchStartedAt());
        assertThat(b.getUpdatedAt()).isEqualTo(NOW.plusSeconds(60));
    }

    @Test
    void onlyTheOwnerCanRescheduleAndOnlyAScheduledRideWithNoDriver() {
        Booking b = scheduled();
        Instant to = NOW.plus(Duration.ofHours(5));

        assertThatThrownBy(() -> b.reschedule(UUID.randomUUID(), to, to, NOW)).isInstanceOf(BookingAccessDeniedException.class);

        b.assignDriver(driver, NOW.plusSeconds(10));
        assertThatThrownBy(() -> b.reschedule(rider, to, to, NOW)).isInstanceOf(RescheduleNotAllowedException.class);

        FareQuote quote = new FareQuote(ServiceType.CAR_MINI, new BigDecimal("6.40"), 16, new BigDecimal("100.00"), "INR");
        Booking ordinary = Booking.request(rider, ServiceType.CAR_MINI, Place.of(12.9756, 77.6050, "A"), Place.of(12.9352, 77.6245, "B"), quote, NOW);
        assertThatThrownBy(() -> ordinary.reschedule(rider, to, to, NOW)).isInstanceOf(RescheduleNotAllowedException.class);
    }
}
