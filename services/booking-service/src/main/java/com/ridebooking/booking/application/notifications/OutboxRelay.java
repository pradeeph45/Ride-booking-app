package com.ridebooking.booking.application.notifications;

import com.ridebooking.booking.domain.OutboxEvent;
import com.ridebooking.booking.domain.OutboxRepository;
import java.time.Clock;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Publishes outbox events to Kafka, oldest first, and marks each one published only after Kafka has acknowledged it.
 * If Kafka is down or slow the events simply stay in the table and go out on a later pass: delivery is at least once
 * (a crash between the acknowledgement and the mark means one event is sent again, which consumers tolerate).
 *
 * <p>A pass stops at the first failure, so one trip's events are never published out of order. Several instances
 * can run this at once: they lock different batches (SKIP LOCKED).
 */
public class OutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);

    private final OutboxRepository outbox;
    private final KafkaTemplate<String, String> kafka;
    private final NotificationProperties props;
    private final Clock clock;
    private final TransactionTemplate tx;

    public OutboxRelay(OutboxRepository outbox, KafkaTemplate<String, String> kafka, NotificationProperties props,
                       Clock clock, TransactionTemplate tx) {
        this.outbox = outbox;
        this.kafka = kafka;
        this.props = props;
        this.clock = clock;
        this.tx = tx;
    }

    @Scheduled(fixedDelayString = "${ridebooking.notifications.relay-interval:1s}")
    public void tick() {
        try {
            publishPending();
        } catch (RuntimeException e) {
            log.warn("Outbox relay pass failed; it will try again", e);
        }
    }

    /** One pass. @return how many events Kafka accepted. */
    public int publishPending() {
        Integer sent = tx.execute(status -> {
            List<OutboxEvent> batch = outbox.lockPending(props.batchSize());
            int ok = 0;
            for (OutboxEvent e : batch) {
                try {
                    kafka.send(e.getTopic(), e.getEventKey(), e.getPayload()).get(props.sendTimeout().toMillis(), TimeUnit.MILLISECONDS);
                    e.published(clock.instant());
                    ok++;
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    e.failed("interrupted");
                    break;
                } catch (Exception failure) {
                    log.warn("Kafka did not accept event {}; it stays in the outbox", e.getId(), failure);
                    e.failed(failure.getClass().getSimpleName() + ": " + failure.getMessage());
                    break; // keep order: later events wait for this one
                }
            }
            return ok;
        });
        return sent == null ? 0 : sent;
    }

    /** Published events older than the retention period are deleted. */
    @Scheduled(fixedDelayString = "1h", initialDelayString = "1m")
    public void purge() {
        try {
            int removed = tx.execute(status -> outbox.deletePublishedBefore(clock.instant().minus(props.retention())));
            if (removed > 0) {
                log.info("Removed {} published outbox events", removed);
            }
        } catch (RuntimeException e) {
            log.warn("Outbox purge failed", e);
        }
    }
}
