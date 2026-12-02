package com.ridebooking.booking.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.ridebooking.booking.domain.Booking;
import com.ridebooking.booking.domain.Place;
import com.ridebooking.booking.domain.ServiceType;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** When cancelling costs money, and when it is free. */
class CancellationPolicyTest {

    static final Instant T = Instant.parse("2026-06-01T10:00:00Z");
    final UUID rider = UUID.randomUUID();
    final UUID driver = UUID.randomUUID();
    final CancellationProperties fees = new CancellationProperties(Duration.ofMinutes(2), new BigDecimal("30"), new BigDecimal("50"));

    private Booking booking(String fare) {
        FareQuote quote = new FareQuote(ServiceType.CAR_MINI, new BigDecimal("6.40"), 16, new BigDecimal(fare), "INR");
        return Booking.request(rider, ServiceType.CAR_MINI, Place.of(12.9756, 77.6050, "A"), Place.of(12.9352, 77.6245, "B"), quote, T);
    }

    @Test
    void cancellingBeforeAnyDriverIsAssignedIsFree() {
        assertThat(CancellationPolicy.feeFor(booking("148.50"), T.plusSeconds(600), fees)).isEqualByComparingTo("0");
    }

    @Test
    void cancellingWithinTheGracePeriodIsFree() {
        Booking b = booking("148.50");
        b.assignDriver(driver, T);

        assertThat(CancellationPolicy.feeFor(b, T.plusSeconds(120), fees)).isEqualByComparingTo("0"); // exactly at the limit
    }

    @Test
    void afterTheGracePeriodTheMatchedFeeApplies() {
        Booking b = booking("148.50");
        b.assignDriver(driver, T);

        assertThat(CancellationPolicy.feeFor(b, T.plusSeconds(121), fees)).isEqualByComparingTo("30.00");
    }

    @Test
    void onceTheDriverHasArrivedTheHigherFeeApplies() {
        Booking b = booking("148.50");
        b.assignDriver(driver, T);
        b.driverArrived(driver, T.plusSeconds(300));

        assertThat(CancellationPolicy.feeFor(b, T.plusSeconds(400), fees)).isEqualByComparingTo("50.00");
    }

    @Test
    void theFeeIsNeverMoreThanTheQuotedFare() {
        Booking b = booking("40.00");
        b.assignDriver(driver, T);
        b.driverArrived(driver, T.plusSeconds(300));

        assertThat(CancellationPolicy.feeFor(b, T.plusSeconds(400), fees)).isEqualByComparingTo("40.00");
    }

    @Test
    void withTheDefaultsCancellingStaysFree() {
        CancellationProperties off = new CancellationProperties(Duration.ofMinutes(2), BigDecimal.ZERO, BigDecimal.ZERO);
        Booking b = booking("148.50");
        b.assignDriver(driver, T);
        b.driverArrived(driver, T.plusSeconds(300));

        assertThat(CancellationPolicy.feeFor(b, T.plusSeconds(900), off)).isEqualByComparingTo("0");
    }

    @Test
    void theFeeIsRecordedByTheCancellationAndNotChangedByARepeat() {
        Booking b = booking("148.50");
        b.assignDriver(driver, T);

        assertThat(b.cancelByRider(rider, T.plusSeconds(200), new BigDecimal("30.00"))).isTrue();
        assertThat(b.cancelByRider(rider, T.plusSeconds(300), new BigDecimal("99.00"))).isFalse();

        assertThat(b.getCancellationFee()).isEqualByComparingTo("30.00");
    }

    @Test
    void aFreeCancellationRecordsNoFee() {
        Booking b = booking("148.50");

        b.cancelByRider(rider, T.plusSeconds(10), BigDecimal.ZERO);

        assertThat(b.getCancellationFee()).isNull();
    }
}
