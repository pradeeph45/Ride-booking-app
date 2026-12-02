package com.ridebooking.booking.domain;

/** PENDING: in flight, or the provider's answer is unknown (money is held back until it is known). SUCCEEDED and FAILED are final. */
public enum RefundStatus {
    PENDING, SUCCEEDED, FAILED
}
