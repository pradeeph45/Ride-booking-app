package com.ridebooking.booking.infrastructure;

import com.ridebooking.booking.application.notifications.NotificationIngest;
import com.ridebooking.booking.application.notifications.NotificationProperties;
import com.ridebooking.booking.application.notifications.OutboxRelay;
import com.ridebooking.booking.domain.OutboxRepository;
import java.time.Clock;
import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.backoff.FixedBackOff;

/**
 * The Kafka half of notifications: creates the topic, runs the outbox relay and the consumer. Switched off with
 * {@code ridebooking.notifications.kafka=false} (tests without a broker): events still land in the outbox table.
 */
@Configuration
@ConditionalOnProperty(name = "ridebooking.notifications.kafka", havingValue = "true", matchIfMissing = true)
public class NotificationKafkaConfig {

    @Bean
    NewTopic bookingEventsTopic(NotificationProperties props) {
        // the broker has automatic topic creation switched off, so we ask for the topic ourselves.
        // Partitioned by booking id; one replica suits a single local broker: raise it in production.
        return TopicBuilder.name(props.topic()).partitions(3).replicas(1).build();
    }

    @Bean
    OutboxRelay outboxRelay(OutboxRepository outbox, KafkaTemplate<String, String> kafka, NotificationProperties props,
                            Clock clock, TransactionTemplate tx) {
        return new OutboxRelay(outbox, kafka, props, clock, tx);
    }

    @Bean
    NotificationListener notificationListener(NotificationIngest ingest) {
        return new NotificationListener(ingest);
    }

    /** A message that keeps failing (database down) is retried a few times, then skipped with an error in the log. */
    @Bean
    DefaultErrorHandler kafkaErrorHandler() {
        return new DefaultErrorHandler(new FixedBackOff(1000L, 5));
    }

    static class NotificationListener {

        private final NotificationIngest ingest;

        NotificationListener(NotificationIngest ingest) {
            this.ingest = ingest;
        }

        @KafkaListener(topics = "${ridebooking.notifications.topic:booking-events}", groupId = "booking-notifications")
        void onEvent(String payload) {
            ingest.handle(payload);
        }
    }
}
