package com.ridebooking.booking.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** One message in a person's inbox. Created from a Kafka event; the only thing that ever changes is when it was read. */
@Entity
@Table(name = "notifications")
public class Notification {

    @Id
    @Column(columnDefinition = "BINARY(16)")
    private UUID id;

    @Column(name = "user_id", nullable = false, updatable = false, columnDefinition = "BINARY(16)")
    private UUID userId;

    @Column(name = "event_id", nullable = false, updatable = false, columnDefinition = "BINARY(16)")
    private UUID eventId;

    @Column(nullable = false, updatable = false, length = 10)
    private String audience;

    @Column(nullable = false, updatable = false, length = 30)
    private String type;

    @Column(nullable = false, updatable = false, length = 100)
    private String title;

    @Column(nullable = false, updatable = false, length = 300)
    private String body;

    @Column(name = "booking_id", updatable = false, columnDefinition = "BINARY(16)")
    private UUID bookingId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "read_at")
    private Instant readAt;

    protected Notification() {
        // for JPA
    }

    public static Notification of(UUID userId, UUID eventId, String audience, String type, String title, String body,
                                  UUID bookingId, Instant now) {
        Notification n = new Notification();
        n.id = UUID.randomUUID();
        n.userId = userId;
        n.eventId = eventId;
        n.audience = audience;
        n.type = type;
        n.title = title;
        n.body = body;
        n.bookingId = bookingId;
        n.createdAt = now;
        return n;
    }

    public UUID getId() { return id; }
    public UUID getUserId() { return userId; }
    public UUID getEventId() { return eventId; }
    public String getAudience() { return audience; }
    public String getType() { return type; }
    public String getTitle() { return title; }
    public String getBody() { return body; }
    public UUID getBookingId() { return bookingId; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getReadAt() { return readAt; }
}
