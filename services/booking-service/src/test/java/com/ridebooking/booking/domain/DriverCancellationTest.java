package com.ridebooking.booking.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ridebooking.booking.application.FareQuote;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** A driver giving a ride up, and a driver closing a ride because the rider never came. */
class DriverCancellationTest {

    static final Instant T = Instant.parse("2026-06-01T10:00:00Z");
    final UUID rider = UUID.randomUUID();
    final UUID driver = UUID.randomUUID();
    final UUID other = UUID.randomUUID();

    private Booking booking() {
        FareQuote quote = new FareQuote(ServiceType.CAR_MINI, new BigDecimal("6.40"), 16, new BigDecimal("148.50"), "INR");
        return Booking.request(rider, ServiceType.CAR_MINI, Place.of(12.9756, 77.6050, "A"), Place.of(12.9352, 77.6245, "B"), quote, T);
    }

    private Booking matched() {
        Booking b = booking();
        b.assignDriver(driver, T.plusSeconds(10));
        return b;
    }

    private Booking arrived() {
        Booking b = matched();
        b.driverArrived(driver, T.plusSeconds(200));
        return b;
    }

    // ---- driver cancels ---------------------------------------------------------------------------------

    @Test
    void aMatchedRideGoesBackToRequestedWithNoDriverAndIsReadyForMatchingAtOnce() {
        Booking b = matched();

        b.cancelByDriver(driver, T.plusSeconds(60));

        assertThat(b.getStatus()).isEqualTo(BookingStatus.REQUESTED);
        assertThat(b.getDriverId()).isNull();
        assertThat(b.getMatchedAt()).isNull();
        assertThat(b.getDispatchAfter()).isEqualTo(T.plusSeconds(60));
        assertThat(b.getCancellationFee()).as("the rider never pays when the driver cancels").isNull();
    }

    @Test
    void anArrivedRideCanBeGivenUpToo() {
        Booking b = arrived();

        b.cancelByDriver(driver, T.plusSeconds(300));

        assertThat(b.getStatus()).isEqualTo(BookingStatus.REQUESTED);
        assertThat(b.getArrivedAt()).isNull();
    }

    @Test
    void aStartedTripCannotBeGivenUp() {
        Booking b = arrived();
        b.start(driver, T.plusSeconds(260));

        assertThatThrownBy(() -> b.cancelByDriver(driver, T.plusSeconds(300))).isInstanceOf(InvalidBookingTransitionException.class);
        assertThat(b.getDriverId()).isEqualTo(driver);
    }

    @Test
    void onlyTheAssignedDriverCanGiveTheRideUp() {
        Booking b = matched();

        assertThatThrownBy(() -> b.cancelByDriver(other, T.plusSeconds(60))).isInstanceOf(BookingAccessDeniedException.class);
        assertThatThrownBy(() -> b.cancelByDriver(rider, T.plusSeconds(60))).isInstanceOf(BookingAccessDeniedException.class);
        assertThat(b.getDriverId()).isEqualTo(driver);
    }

    @Test
    void aRideThatWasGivenUpCanBeTakenByAnotherDriver() {
        Booking b = matched();
        b.cancelByDriver(driver, T.plusSeconds(60));

        b.assignDriver(other, T.plusSeconds(90));

        assertThat(b.getStatus()).isEqualTo(BookingStatus.MATCHED);
        assertThat(b.getDriverId()).isEqualTo(other);
        assertThat(b.getMatchedAt()).isEqualTo(T.plusSeconds(90));
    }

    @Test
    void theRiderCanStillCancelFreelyAfterTheirDriverGaveUp() {
        Booking b = matched();
        b.cancelByDriver(driver, T.plusSeconds(60));

        b.cancelByRider(rider, T.plusSeconds(120));

        assertThat(b.getStatus()).isEqualTo(BookingStatus.CANCELLED);
    }

    // ---- no-show ------------------------------------------------------------------------------------------

    @Test
    void theArrivalTimeIsRecordedOnce() {
        Booking b = arrived();
        b.driverArrived(driver, T.plusSeconds(999)); // a retry

        assertThat(b.getArrivedAt()).isEqualTo(T.plusSeconds(200));
    }

    @Test
    void aNoShowClosesTheRideAndRecordsTheFee() {
        Booking b = arrived();

        assertThat(b.markNoShow(driver, T.plusSeconds(600), new BigDecimal("25.00"))).isTrue();

        assertThat(b.getStatus()).isEqualTo(BookingStatus.NO_SHOW);
        assertThat(b.getCancellationFee()).isEqualByComparingTo("25.00");
        assertThat(b.getDriverId()).isEqualTo(driver);
    }

    @Test
    void aNoShowWithNoFeeRecordsNoFee() {
        Booking b = arrived();

        b.markNoShow(driver, T.plusSeconds(600), BigDecimal.ZERO);

        assertThat(b.getStatus()).isEqualTo(BookingStatus.NO_SHOW);
        assertThat(b.getCancellationFee()).isNull();
    }

    @Test
    void repeatingANoShowChangesNothing() {
        Booking b = arrived();
        b.markNoShow(driver, T.plusSeconds(600), new BigDecimal("25.00"));

        assertThat(b.markNoShow(driver, T.plusSeconds(900), new BigDecimal("99.00"))).isFalse();
        assertThat(b.getCancellationFee()).isEqualByComparingTo("25.00");
    }

    @Test
    void aNoShowNeedsTheDriverToHaveArrivedAndToBeTheAssignedDriver() {
        assertThatThrownBy(() -> matched().markNoShow(driver, T.plusSeconds(600), BigDecimal.ZERO))
                .isInstanceOf(InvalidBookingTransitionException.class);
        assertThatThrownBy(() -> arrived().markNoShow(other, T.plusSeconds(600), BigDecimal.ZERO))
                .isInstanceOf(BookingAccessDeniedException.class);
    }

    @Test
    void aFinishedNoShowCannotBeCancelledByTheRiderAnyMore() {
        Booking b = arrived();
        b.markNoShow(driver, T.plusSeconds(600), BigDecimal.ZERO);

        assertThatThrownBy(() -> b.cancelByRider(rider, T.plusSeconds(700))).isInstanceOf(InvalidBookingTransitionException.class);
    }

    @Test
    void aNoShowFeeBecomesAPaymentLikeACancellationFee() {
        Booking b = arrived();
        b.markNoShow(driver, T.plusSeconds(600), new BigDecimal("25.00"));

        Payment fee = Payment.forCancellationFee(b, T.plusSeconds(601));

        assertThat(fee.getKind()).isEqualTo(PaymentKind.CANCELLATION_FEE);
        assertThat(fee.getAmount()).isEqualByComparingTo("25.00");
    }
}
