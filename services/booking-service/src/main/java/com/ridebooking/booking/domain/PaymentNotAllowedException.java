package com.ridebooking.booking.domain;

/** A trip is paid for only once it is completed. */
public class PaymentNotAllowedException extends RuntimeException {

    public PaymentNotAllowedException() {
        super("A trip can be paid for once it is completed");
    }
}
