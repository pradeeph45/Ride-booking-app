package com.ridebooking.booking.domain;

/** Too many wrong codes were entered: the delivery can no longer be completed with the code, and support must step in. */
public class DeliveryCodeLockedException extends RuntimeException {
    public DeliveryCodeLockedException() {
        super("Too many wrong delivery codes. Contact support to complete this delivery.");
    }
}
