package com.ridebooking.booking.application;

/** The requested pickup time is not allowed. The message is written for the rider, so it is safe to show. */
public class InvalidScheduleException extends IllegalArgumentException {
    public InvalidScheduleException(String message) {
        super(message);
    }
}
