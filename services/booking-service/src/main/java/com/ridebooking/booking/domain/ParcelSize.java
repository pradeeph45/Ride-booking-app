package com.ridebooking.booking.domain;

import java.math.BigDecimal;

/** How big a parcel is. The size decides the price (a multiplier) and the heaviest weight it may have. */
public enum ParcelSize {
    SMALL("5"),
    MEDIUM("15"),
    LARGE("30");

    private final BigDecimal maxWeightKg;

    ParcelSize(String maxWeightKg) {
        this.maxWeightKg = new BigDecimal(maxWeightKg);
    }

    public BigDecimal maxWeightKg() {
        return maxWeightKg;
    }

    /** Only vehicles that can actually carry it. A large parcel does not fit on a bike. */
    public boolean fitsOn(ServiceType type) {
        return switch (type) {
            case BIKE -> this != LARGE;
            case AUTO, CAR_MINI -> true;
            default -> false; // parcels are not offered on the premium cars
        };
    }
}
