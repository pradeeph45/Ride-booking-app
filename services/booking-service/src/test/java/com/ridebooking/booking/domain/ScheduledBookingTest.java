package com.ridebooking.booking.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ridebooking.booking.application.BookingService;
import com.ridebooking.booking.application.CurrentUser;
import com.ridebooking.booking.application.FareCalculator;
import com.ridebooking.booking.application.FareQuote;
import com.ridebooking.booking.application.InvalidScheduleException;
import com.ridebooking.booking.application.RequestFingerprint;
import com.ridebooking.booking.application.ScheduleProperties;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ScheduledBookingTest {

    static final Instant NOW = Instant.parse("2026-06-01T10:00:00Z");
    static final Place A = Place.of(12.9756, 77.6050, "A");
    static final Place B = Place.of(12.9352, 77.6245, "B");
    static final ScheduleProperties RULES = new ScheduleProperties(Duration.ofMinutes(15), Duration.ofDays(30), Duration.ofMinutes(10),
            Duration.ofMinutes(5), Duration.ofMinutes(5));

    private Booking scheduled(Instant pickupAt) {
        FareQuote quote = new FareQuote(ServiceType.CAR_MINI, new BigDecimal("6.40"), 16, new BigDecimal("148.50"), "INR");
        return Booking.request(UUID.randomUUID(), ServiceType.CAR_MINI, A, B, quote, NOW, null, null,
                pickupAt, pickupAt.minus(RULES.leadTime()));
    }

    @Test
    void scheduledRideWaitsUntilTheLeadTimeBeforeMatchingStarts() {
        Instant pickupAt = NOW.plus(Duration.ofHours(2));

        Booking b = scheduled(pickupAt);

        assertThat(b.getStatus()).isEqualTo(BookingStatus.REQUESTED);
        assertThat(b.getScheduledFor()).isEqualTo(pickupAt);
        assertThat(b.getSearchStartedAt()).isEqualTo(pickupAt.minus(Duration.ofMinutes(10)));
        assertThat(b.getDispatchAfter()).isEqualTo(b.getSearchStartedAt()); // not before, so matching ignores it until then
    }

    @Test
    void rideNowIsUnchanged() {
        FareQuote quote = new FareQuote(ServiceType.CAR_MINI, new BigDecimal("6.40"), 16, new BigDecimal("148.50"), "INR");
        Booking b = Booking.request(UUID.randomUUID(), ServiceType.CAR_MINI, A, B, quote, NOW);

        assertThat(b.getScheduledFor()).isNull();
        assertThat(b.getSearchStartedAt()).isNull();
        assertThat(b.getDispatchAfter()).isEqualTo(NOW);
    }

    @Test
    void cancellingAScheduledRideBeforeMatchingCostsNothing() {
        Booking b = scheduled(NOW.plus(Duration.ofHours(2)));

        b.cancelByRider(b.getRiderId(), NOW.plusSeconds(60));

        assertThat(b.getStatus()).isEqualTo(BookingStatus.CANCELLED);
        assertThat(b.getCancellationFee()).isNull();
    }

    @Test
    void scheduleChangesTheFingerprintSoAReusedKeyWithADifferentTimeIsCaught() {
        String now = RequestFingerprint.of(ServiceType.CAR_MINI, A, B);
        String sameAsNow = RequestFingerprint.of(ServiceType.CAR_MINI, A, B, null);
        String later = RequestFingerprint.of(ServiceType.CAR_MINI, A, B, NOW.plus(Duration.ofHours(2)));
        String muchLater = RequestFingerprint.of(ServiceType.CAR_MINI, A, B, NOW.plus(Duration.ofHours(3)));

        assertThat(sameAsNow).isEqualTo(now);
        assertThat(later).isNotEqualTo(now).isNotEqualTo(muchLater);
    }

    @Test
    void serviceRejectsTimesTooSoonOrTooFarAway() {
        BookingService service = new BookingService(null, null, (FareCalculator) null, Clock.fixed(NOW, ZoneOffset.UTC),
                null, null, null, null, null, null, null, null, null, RULES, null, null, null, null, null, null);
        CurrentUser rider = new CurrentUser(UUID.randomUUID(), CurrentUser.Role.RIDER);

        assertThatThrownBy(() -> service.create(rider, ServiceType.CAR_MINI, A, B, null, NOW.plus(Duration.ofMinutes(5))))
                .isInstanceOf(InvalidScheduleException.class).hasMessageContaining("15 minutes");
        assertThatThrownBy(() -> service.create(rider, ServiceType.CAR_MINI, A, B, null, NOW.minus(Duration.ofHours(1))))
                .isInstanceOf(InvalidScheduleException.class);
        assertThatThrownBy(() -> service.create(rider, ServiceType.CAR_MINI, A, B, null, NOW.plus(Duration.ofDays(31))))
                .isInstanceOf(InvalidScheduleException.class).hasMessageContaining("30 days");
    }
}
