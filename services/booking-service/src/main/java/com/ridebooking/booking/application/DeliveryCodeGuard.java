package com.ridebooking.booking.application;

import com.ridebooking.booking.domain.BookingNotFoundException;
import com.ridebooking.booking.domain.DeliveryCodeLockedException;
import com.ridebooking.booking.domain.ParcelDetails;
import com.ridebooking.booking.domain.ParcelDetailsRepository;
import com.ridebooking.booking.domain.WrongDeliveryCodeException;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Checks the delivery code a driver typed. A wrong guess is counted in its OWN transaction, because the caller's
 * transaction rolls back when this throws, and a counter that rolled back would give a driver unlimited guesses.
 */
@Component
public class DeliveryCodeGuard {

    private final ParcelDetailsRepository parcels;
    private final ParcelProperties props;
    private final TransactionTemplate separateTx;

    public DeliveryCodeGuard(ParcelDetailsRepository parcels, ParcelProperties props, PlatformTransactionManager txManager) {
        this.parcels = parcels;
        this.props = props;
        this.separateTx = new TransactionTemplate(txManager);
        this.separateTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /**
     * @throws IllegalArgumentException      when no code was entered (not counted: nothing was guessed)
     * @throws DeliveryCodeLockedException   when too many wrong codes were already entered
     * @throws WrongDeliveryCodeException    when the code is wrong (this attempt is counted)
     */
    public void verify(UUID bookingId, String entered) {
        ParcelDetails parcel = parcels.findById(bookingId).orElseThrow(BookingNotFoundException::new);
        if (entered == null || entered.isBlank()) {
            throw new IllegalArgumentException("Enter the receiver's delivery code to complete this delivery");
        }
        if (failedAttempts(bookingId) >= props.maxCodeAttempts()) {
            throw new DeliveryCodeLockedException();
        }
        if (parcel.codeMatches(entered)) {
            return;
        }
        separateTx.executeWithoutResult(s -> parcels.recordFailedAttempt(bookingId));
        int left = Math.max(0, props.maxCodeAttempts() - failedAttempts(bookingId));
        if (left == 0) {
            throw new DeliveryCodeLockedException();
        }
        throw new WrongDeliveryCodeException(left);
    }

    /**
     * Read in a fresh transaction: inside the caller's transaction MySQL would keep showing the value from when that
     * transaction began, hiding wrong guesses committed a moment ago.
     */
    private int failedAttempts(UUID bookingId) {
        Integer n = separateTx.execute(s -> parcels.failedAttempts(bookingId));
        return n == null ? 0 : n;
    }
}
