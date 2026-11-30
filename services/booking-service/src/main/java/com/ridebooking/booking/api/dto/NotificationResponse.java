package com.ridebooking.booking.api.dto;

import com.ridebooking.booking.domain.Notification;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** One inbox entry, and the inbox as a whole with its unread count. */
public record NotificationResponse(UUID id, String audience, String type, String title, String body, UUID bookingId,
                                   Instant createdAt, boolean read) {

    public static NotificationResponse from(Notification n) {
        return new NotificationResponse(n.getId(), n.getAudience(), n.getType(), n.getTitle(), n.getBody(),
                n.getBookingId(), n.getCreatedAt(), n.getReadAt() != null);
    }

    public record Inbox(long unread, List<NotificationResponse> items) { }
}
