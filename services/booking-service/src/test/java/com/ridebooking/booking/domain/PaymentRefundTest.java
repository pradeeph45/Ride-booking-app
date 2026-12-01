package com.ridebooking.booking.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ridebooking.booking.application.FareQuote;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Refund bookkeeping on a payment: never refund more than was paid, never twice. */
class PaymentRefundTest {

    static final Instant T = Instant.parse("2026-06-01T10:00:00Z");
    final UUID rider = UUID.randomUUID();
    final UUID driver = UUID.randomUUID();
    final UUID admin = UUID.randomUUID();

    private Payment paidPayment() {
        FareQuote quote = new FareQuote(ServiceType.CAR_MINI, new BigDecimal("6.40"), 16, new BigDecimal("100.00"), "INR");
        Booking b = Booking.request(rider, ServiceType.CAR_MINI, Place.of(12.9756, 77.6050, "A"), Place.of(12.9352, 77.6245, "B"), quote, T);
        b.assignDriver(driver, T);
        b.driverArrived(driver, T);
        b.start(driver, T);
        b.complete(driver, T);
        Payment p = Payment.forTrip(b, T);
        p.succeeded("REF-1", T);
        return p;
    }

    @Test
    void aPaidPaymentIsRefundableInFull() {
        assertThat(paidPayment().refundable()).isEqualByComparingTo("100.00");
    }

    @Test
    void anUnpaidPaymentHasNothingToRefund() {
        Payment p = paidPayment();
        FareQuote quote = new FareQuote(ServiceType.CAR_MINI, new BigDecimal("6.40"), 16, new BigDecimal("100.00"), "INR");
        Booking b = Booking.request(rider, ServiceType.CAR_MINI, Place.of(1, 1, "A"), Place.of(2, 2, "B"), quote, T);
        b.assignDriver(driver, T);
        b.driverArrived(driver, T);
        b.start(driver, T);
        b.complete(driver, T);
        Payment pending = Payment.forTrip(b, T);

        assertThat(p.refundable()).isPositive();
        assertThat(pending.refundable()).isEqualByComparingTo("0");
    }

    @Test
    void partialRefundsAddUpButNeverPastTheAmountPaid() {
        Payment p = paidPayment();

        p.reserveRefund(new BigDecimal("60.00"), T);
        p.reserveRefund(new BigDecimal("40.00"), T);

        assertThat(p.refundable()).isEqualByComparingTo("0");
        assertThatThrownBy(() -> p.reserveRefund(new BigDecimal("0.01"), T)).isInstanceOf(IllegalStateException.class);
        assertThat(p.getRefundedAmount()).isEqualByComparingTo("100.00");
    }

    @Test
    void aSingleRefundCannotExceedWhatIsLeft() {
        Payment p = paidPayment();
        p.reserveRefund(new BigDecimal("70.00"), T);

        assertThatThrownBy(() -> p.reserveRefund(new BigDecimal("30.01"), T)).isInstanceOf(IllegalStateException.class);
        assertThat(p.getRefundedAmount()).isEqualByComparingTo("70.00");
    }

    @Test
    void aRefusedRefundGivesTheMoneyBack() {
        Payment p = paidPayment();
        p.reserveRefund(new BigDecimal("40.00"), T);

        p.releaseRefund(new BigDecimal("40.00"), T);

        assertThat(p.refundable()).isEqualByComparingTo("100.00");
    }

    @Test
    void aRefundOutcomeIsFinal() {
        Payment p = paidPayment();
        Refund r = Refund.request(p, new BigDecimal("10.00"), "Driver was rude", "key-12345678", admin, T);

        assertThat(r.succeeded("RF-1", T)).isTrue();
        assertThat(r.succeeded("RF-2", T)).isFalse();
        assertThat(r.failed("late", T)).isFalse();
        assertThat(r.getStatus()).isEqualTo(RefundStatus.SUCCEEDED);
        assertThat(r.getProviderRef()).isEqualTo("RF-1");
    }

    @Test
    void aCancellationFeeNeedsACancelledRideWithAFee() {
        FareQuote quote = new FareQuote(ServiceType.CAR_MINI, new BigDecimal("6.40"), 16, new BigDecimal("100.00"), "INR");
        Booking b = Booking.request(rider, ServiceType.CAR_MINI, Place.of(1, 1, "A"), Place.of(2, 2, "B"), quote, T);
        b.assignDriver(driver, T);
        b.cancelByRider(rider, T.plusSeconds(300), new BigDecimal("30.00"));

        Payment fee = Payment.forCancellationFee(b, T);

        assertThat(fee.getKind()).isEqualTo(PaymentKind.CANCELLATION_FEE);
        assertThat(fee.getAmount()).isEqualByComparingTo("30.00");

        Booking free = Booking.request(rider, ServiceType.CAR_MINI, Place.of(1, 1, "A"), Place.of(2, 2, "B"), quote, T);
        free.cancelByRider(rider, T);
        assertThatThrownBy(() -> Payment.forCancellationFee(free, T)).isInstanceOf(IllegalStateException.class);
    }
}
