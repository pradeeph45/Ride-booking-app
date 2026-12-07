package com.ridebooking.booking.domain;

/** Only a scheduled ride that has no driver yet can be moved to another time. */
public class RescheduleNotAllowedException extends RuntimeException {
    public RescheduleNotAllowedException() {
        super("Only a scheduled ride that has no driver yet can be rescheduled");
    }
}
