package com.ridebooking.booking.domain;

/** What a charge is for. Only trip fares get an invoice. */
public enum PaymentKind {
    TRIP_FARE, CANCELLATION_FEE
}
