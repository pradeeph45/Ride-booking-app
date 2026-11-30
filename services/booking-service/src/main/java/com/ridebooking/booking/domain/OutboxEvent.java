package com.ridebooking.booking.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * A message waiting to go to Kafka. It is saved in the same transaction as the change it announces, so the message
 * exists if and only if the change committed. A relay publishes it afterwards, retrying until Kafka accepts it.
 */
@Entity
@Table(name = "outbox_events")
public class OutboxEvent {

    public static final int MAX_ERROR = 200;

    @Id
    @Column(columnDefinition = "BINARY(16)")
    private UUID id;

    @Column(nullable = false, updatable = false, length = 100)
    private String topic;

    @Column(name = "event_key", nullable = false, updatable = false, length = 100)
    private String eventKey;

    @Column(nullable = false, updatable = false, columnDefinition = "TEXT")
    private String payload;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "published_at")
    private Instant publishedAt;

    @Column(nullable = false)
    private int attempts;

    @Column(name = "last_error", length = MAX_ERROR)
    private String lastError;

    protected OutboxEvent() {
        // for JPA
    }

    public static OutboxEvent of(UUID id, String topic, String key, String payload, Instant now) {
        OutboxEvent e = new OutboxEvent();
        e.id = id;
        e.topic = topic;
        e.eventKey = key;
        e.payload = payload;
        e.createdAt = now;
        return e;
    }

    public void published(Instant now) {
        attempts++;
        publishedAt = now;
        lastError = null;
    }

    public void failed(String reason) {
        attempts++;
        lastError = reason == null ? null : reason.length() <= MAX_ERROR ? reason : reason.substring(0, MAX_ERROR);
    }

    public UUID getId() { return id; }
    public String getTopic() { return topic; }
    public String getEventKey() { return eventKey; }
    public String getPayload() { return payload; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getPublishedAt() { return publishedAt; }
    public int getAttempts() { return attempts; }
    public String getLastError() { return lastError; }
}
