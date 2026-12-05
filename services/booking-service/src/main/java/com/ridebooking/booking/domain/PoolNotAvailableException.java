package com.ridebooking.booking.domain;

/** The driver can no longer take this shared rider (the car filled up, a rider was picked up, or the routes differ). */
public class PoolNotAvailableException extends RuntimeException {
    public PoolNotAvailableException() {
        super("This shared ride can no longer be added to your current trip");
    }
}
