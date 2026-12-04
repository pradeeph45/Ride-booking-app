package com.ridebooking.booking.application;

import com.ridebooking.booking.domain.Booking;
import com.ridebooking.booking.domain.BookingStatus;
import java.math.BigDecimal;
import java.time.Instant;

/**
 * The fee a rider would owe if they cancelled right now. No fee before a driver is assigned, none inside the grace
 * period, then a flat fee that is higher once the driver has arrived. Pure rules, no I/O.
 *
 * <p>The fee is never more than the quoted fare (nobody pays more to cancel than the trip would have cost).
 */
public final class CancellationPolicy {

    private CancellationPolicy() {}

    /** @return the fee, or {@link BigDecimal#ZERO} when cancelling is free */
    public static BigDecimal feeFor(Booking booking, Instant now, CancellationProperties p) {
        BigDecimal fee = switch (booking.getStatus()) {
            case MATCHED -> withinGrace(booking, now, p) ? BigDecimal.ZERO : p.feeMatched();
            case ARRIVED -> withinGrace(booking, now, p) ? BigDecimal.ZERO : p.feeArrived();
            default -> BigDecimal.ZERO; // REQUESTED: no driver committed. STARTED/terminal: cannot be cancelled anyway
        };
        if (fee == null || fee.signum() <= 0) {
            return BigDecimal.ZERO;
        }
        return fee.min(booking.getEstimatedFare()).setScale(2, java.math.RoundingMode.HALF_UP);
    }

    /** The fee for a rider no-show: the configured amount, never more than the quoted fare. Zero when there is none. */
    public static BigDecimal noShowFee(Booking booking, CancellationProperties p) {
        BigDecimal fee = p.feeNoShow();
        if (fee == null || fee.signum() <= 0) {
            return BigDecimal.ZERO;
        }
        return fee.min(booking.getEstimatedFare()).setScale(2, java.math.RoundingMode.HALF_UP);
    }

    /** The earliest moment the driver may close the ride as a no-show, or null if the driver has not arrived. */
    public static Instant noShowAllowedAt(Booking booking, CancellationProperties p) {
        return booking.getArrivedAt() == null ? null : booking.getArrivedAt().plus(p.noShowWait());
    }

    private static boolean withinGrace(Booking b, Instant now, CancellationProperties p) {
        return b.getMatchedAt() != null && !now.isAfter(b.getMatchedAt().plus(p.gracePeriod()));
    }
}
