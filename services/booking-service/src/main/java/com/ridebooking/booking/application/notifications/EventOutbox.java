package com.ridebooking.booking.application.notifications;

import com.ridebooking.booking.application.notifications.BookingEvent.Type;
import com.ridebooking.booking.domain.Booking;
import com.ridebooking.booking.domain.OutboxEvent;
import com.ridebooking.booking.domain.OutboxRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Records "this just happened" in the outbox. It REQUIRES a running transaction: the event must commit or roll back
 * together with the change it describes, never separately. Calling it outside one fails loudly.
 */
@Component
public class EventOutbox {

    private final OutboxRepository outbox;
    private final NotificationProperties props;
    private final Clock clock;
    private final ReceiverNotices receiverNotices;

    public EventOutbox(OutboxRepository outbox, NotificationProperties props, Clock clock,
                       ReceiverNotices receiverNotices) {
        this.outbox = outbox;
        this.props = props;
        this.clock = clock;
        this.receiverNotices = receiverNotices;
    }

    /** A booking just moved to its current status. Statuses nobody needs to hear about (REQUESTED) record nothing. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void statusChanged(Booking b) {
        Type type = switch (b.getStatus()) {
            case MATCHED -> Type.RIDE_MATCHED;
            case ARRIVED -> Type.DRIVER_ARRIVED;
            case STARTED -> b.isParcel() ? Type.PARCEL_PICKED_UP : Type.TRIP_STARTED;
            case COMPLETED -> b.isParcel() ? Type.PARCEL_DELIVERED : Type.TRIP_COMPLETED;
            case CANCELLED -> Type.RIDE_CANCELLED;
            case EXPIRED -> b.getScheduledFor() != null ? Type.SCHEDULED_NO_DRIVER : Type.RIDE_EXPIRED;
            case NO_SHOW -> Type.RIDE_NO_SHOW;
            default -> null;
        };
        if (type != null) {
            save(type, b, type == Type.TRIP_COMPLETED || type == Type.PARCEL_DELIVERED ? b.getFinalFare() : null, null);
        }
        if (b.isParcel()) {
            receiverNotices.parcelStatusChanged(b);
        }
    }

    /** The driver gave the ride up and it is back in matching (the booking no longer has a driver). */
    @Transactional(propagation = Propagation.MANDATORY)
    public void driverCancelled(Booking b) {
        save(Type.DRIVER_CANCELLED, b, null, null);
    }

    /** A ride was booked for later. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void rideScheduled(Booking b) {
        save(Type.RIDE_SCHEDULED, b, null, null);
    }

    /** The driver search for a scheduled ride has begun. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void scheduledSearchStarted(Booking b) {
        save(Type.SCHEDULED_SEARCH_STARTED, b, null, null);
    }

    /** Pickup is close and there is still no driver. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void scheduledStillSearching(Booking b) {
        save(Type.SCHEDULED_STILL_SEARCHING, b, null, null);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void rideRescheduled(Booking b) {
        save(Type.RIDE_RESCHEDULED, b, null, null);
    }

    /** Another rider joined the car this booking is in (the event is about THIS booking's rider). */
    @Transactional(propagation = Propagation.MANDATORY)
    public void poolRiderJoined(Booking existing) {
        save(Type.POOL_RIDER_JOINED, existing, null, null);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void paymentSucceeded(Booking b, BigDecimal amount, String invoiceNumber) {
        save(Type.PAYMENT_SUCCEEDED, b, amount, invoiceNumber);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void paymentFailed(Booking b, BigDecimal amount) {
        save(Type.PAYMENT_FAILED, b, amount, null);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void paymentRefunded(Booking b, BigDecimal amount) {
        save(Type.PAYMENT_REFUNDED, b, amount, null);
    }

    private void save(Type type, Booking b, BigDecimal amount, String invoiceNumber) {
        UUID id = UUID.randomUUID();
        var now = clock.instant();
        BookingEvent event = new BookingEvent(id, type, b.getId(), b.getRiderId(), b.getDriverId(), amount,
                b.getCurrency(), invoiceNumber, now);
        outbox.save(OutboxEvent.of(id, props.topic(), b.getId().toString(), event.toJson(), now));
    }
}
