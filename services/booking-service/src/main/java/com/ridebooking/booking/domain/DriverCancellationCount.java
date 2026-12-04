package com.ridebooking.booking.domain;

import java.util.UUID;

/** How many rides a driver cancelled after taking them, in some period. */
public interface DriverCancellationCount {

    UUID getActorId();

    long getTotal();
}
