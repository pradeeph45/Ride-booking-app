package com.ridebooking.booking.domain;

/** The refund cannot be made: nothing paid, nothing left to refund, or a bad amount. */
public class RefundNotAllowedException extends RuntimeException {

    public RefundNotAllowedException(String message) {
        super(message);
    }
}
