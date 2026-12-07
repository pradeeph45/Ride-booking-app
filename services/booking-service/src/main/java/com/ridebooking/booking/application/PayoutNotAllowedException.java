package com.ridebooking.booking.application;

/** There is nothing to pay out yet, or it is below the minimum. */
public class PayoutNotAllowedException extends RuntimeException {
    public PayoutNotAllowedException(String message) {
        super(message);
    }
}
