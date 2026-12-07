package com.ridebooking.booking.application.notifications;

import com.ridebooking.booking.application.matching.AfterTransaction;
import com.ridebooking.booking.domain.Booking;
import com.ridebooking.booking.domain.BookingStatus;
import com.ridebooking.booking.domain.ParcelDetails;
import com.ridebooking.booking.domain.ParcelDetailsRepository;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * Tells a parcel's receiver that it is on its way (with the delivery code to hand over) and that it was delivered.
 * Sent only after the database change commits, and a failure to send never fails the trip.
 */
@Component
public class ReceiverNotices {

    private static final Logger log = LoggerFactory.getLogger(ReceiverNotices.class);

    private final ParcelDetailsRepository parcels;
    private final ObjectProvider<ReceiverNotifier> notifier;

    public ReceiverNotices(ParcelDetailsRepository parcels, ObjectProvider<ReceiverNotifier> notifier) {
        this.parcels = parcels;
        this.notifier = notifier;
    }

    /** The text for a status, or empty when the receiver needs nothing at this step. Pure, so it is easy to test. */
    public static Optional<String> messageFor(BookingStatus status, ParcelDetails p) {
        return switch (status) {
            case STARTED -> Optional.of("Hi " + p.getReceiverName() + ", a parcel from " + p.getSenderName()
                    + " is on its way to you. Your delivery code is " + p.getDeliveryCode()
                    + ". Give it to the driver only when you have the parcel in your hands.");
            case COMPLETED -> Optional.of("Hi " + p.getReceiverName() + ", the parcel from " + p.getSenderName() + " was delivered.");
            default -> Optional.empty();
        };
    }

    /** Call inside the transaction that changed the parcel's status. */
    public void parcelStatusChanged(Booking b) {
        ReceiverNotifier out = notifier.getIfAvailable();
        if (out == null || (b.getStatus() != BookingStatus.STARTED && b.getStatus() != BookingStatus.COMPLETED)) {
            return;
        }
        BookingStatus status = b.getStatus();
        parcels.findById(b.getId()).ifPresent(p -> messageFor(status, p).ifPresent(text ->
                AfterTransaction.onCommit(() -> {
                    try {
                        out.send(p.getReceiverPhone(), text);
                    } catch (RuntimeException e) {
                        // never log the number or the text (it holds the delivery code)
                        log.warn("Could not message the receiver of parcel {}: {}", b.getId(), e.getClass().getSimpleName());
                    }
                })));
    }
}
