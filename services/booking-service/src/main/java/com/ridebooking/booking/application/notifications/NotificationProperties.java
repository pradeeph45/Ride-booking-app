package com.ridebooking.booking.application.notifications;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("ridebooking.notifications")
public record NotificationProperties(
        /* false in tests that have no Kafka: events are still written to the outbox, nothing is sent or consumed */
        @DefaultValue("true") boolean kafka,
        @DefaultValue("booking-events") String topic,
        /* how often the relay looks for unpublished events */
        @DefaultValue("1s") Duration relayInterval,
        /* events taken per pass; a pass holds a database transaction open while Kafka answers, so keep it small */
        @DefaultValue("20") int batchSize,
        /* give up waiting for one Kafka acknowledgement after this; the event stays in the outbox for the next pass */
        @DefaultValue("5s") Duration sendTimeout,
        /* published events are deleted after this */
        @DefaultValue("7d") Duration retention) {
}
