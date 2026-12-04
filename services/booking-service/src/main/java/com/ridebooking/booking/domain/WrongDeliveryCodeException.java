package com.ridebooking.booking.domain;

/** The code the driver typed is not the parcel's delivery code. */
public class WrongDeliveryCodeException extends RuntimeException {

    private final int attemptsLeft;

    public WrongDeliveryCodeException(int attemptsLeft) {
        super("That delivery code is not correct. " + attemptsLeft + " attempt(s) left.");
        this.attemptsLeft = attemptsLeft;
    }

    public int attemptsLeft() {
        return attemptsLeft;
    }
}
