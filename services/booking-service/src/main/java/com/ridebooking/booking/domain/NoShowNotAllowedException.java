package com.ridebooking.booking.domain;

import java.time.Instant;

/** The driver tried to close the ride as a rider no-show before the rider had been given the full waiting time. */
public class NoShowNotAllowedException extends RuntimeException {

    private final Instant allowedAt;

    public NoShowNotAllowedException(Instant allowedAt) {
        super(allowedAt == null
                ? "The ride can be closed as a no-show only after the driver has arrived"
                : "The rider can be marked a no-show only after " + allowedAt);
        this.allowedAt = allowedAt;
    }

    /** When the no-show becomes allowed, or null if the driver has not arrived yet. */
    public Instant getAllowedAt() {
        return allowedAt;
    }
}
