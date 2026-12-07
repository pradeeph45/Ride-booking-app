package com.ridebooking.booking.application.notifications;

/**
 * Sends a short text to a parcel's receiver, who is not a user of the app. Implement this with an SMS or WhatsApp
 * provider and expose it as a bean. With no bean, receivers are simply not messaged (the sender still sees
 * everything in the app). Implementations must not log the message: it can contain the delivery code.
 */
public interface ReceiverNotifier {

    /** @param phone the receiver's number as the sender typed it (international format) */
    void send(String phone, String message);
}
