package com.ridebooking.booking.domain;

/** Also used for someone else's notification, so ids cannot be probed. */
public class NotificationNotFoundException extends RuntimeException {

    public NotificationNotFoundException() {
        super("Notification not found");
    }
}
