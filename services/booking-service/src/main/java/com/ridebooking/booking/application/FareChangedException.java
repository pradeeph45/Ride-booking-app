package com.ridebooking.booking.application;

import java.math.BigDecimal;

/** The price is now higher than the one the rider saw (for example surge started). They must agree to the new one. */
public class FareChangedException extends RuntimeException {

    private final BigDecimal newFare;

    public FareChangedException(BigDecimal newFare, String currency) {
        super("The fare changed to " + newFare.toPlainString() + " " + currency + ". Please check it and book again.");
        this.newFare = newFare;
    }

    public BigDecimal newFare() {
        return newFare;
    }
}
