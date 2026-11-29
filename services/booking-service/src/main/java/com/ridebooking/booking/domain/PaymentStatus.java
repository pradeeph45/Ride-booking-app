package com.ridebooking.booking.domain;

/** PENDING: not charged yet, or the outcome is unknown. SUCCEEDED is final. FAILED can be retried by the rider. */
public enum PaymentStatus {
    PENDING, SUCCEEDED, FAILED
}
