package com.ridebooking.booking.application.notifications;

import com.ridebooking.booking.domain.Notification;
import com.ridebooking.booking.domain.NotificationRepository;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Turns one Kafka message into inbox entries. Kafka delivers at least once, so the same event can arrive twice: the
 * unique (event, person) index makes the second copy a harmless no-op. A malformed message is dropped with a warning
 * instead of being retried forever. A database failure is thrown, so Kafka redelivers the message.
 */
@Service
public class NotificationIngest {

    private static final Logger log = LoggerFactory.getLogger(NotificationIngest.class);

    private final NotificationRepository notifications;
    private final TransactionTemplate tx;

    public NotificationIngest(NotificationRepository notifications, PlatformTransactionManager txManager) {
        this.notifications = notifications;
        this.tx = new TransactionTemplate(txManager);
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /** @return how many new notifications this message produced (0 for a duplicate or a message we cannot read) */
    public int handle(String json) {
        Optional<BookingEvent> parsed = BookingEvent.parse(json);
        if (parsed.isEmpty()) {
            log.warn("Ignoring a malformed booking event");
            return 0;
        }
        BookingEvent event = parsed.get();
        int created = 0;
        for (NotificationFactory.Draft d : NotificationFactory.draftsFor(event)) {
            try {
                tx.executeWithoutResult(status -> notifications.saveAndFlush(Notification.of(
                        d.userId(), event.eventId(), d.audience(), event.type().name(), d.title(), d.body(),
                        event.bookingId(), event.occurredAt())));
                created++;
            } catch (DataIntegrityViolationException alreadyDelivered) {
                log.debug("Event {} was already delivered to {}", event.eventId(), d.userId());
            }
        }
        return created;
    }
}
