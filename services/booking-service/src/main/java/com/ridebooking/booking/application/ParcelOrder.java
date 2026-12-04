package com.ridebooking.booking.application;

import com.ridebooking.booking.domain.ParcelSize;
import java.math.BigDecimal;

/** What the rider tells us about a parcel when booking a delivery. */
public record ParcelOrder(String senderName, String senderPhone, String receiverName, String receiverPhone,
                          ParcelSize size, BigDecimal weightKg, String description, String notes) {

    /** Rules that need more than one field. Messages are written for the rider, so they are safe to show. */
    public void validateFor(com.ridebooking.booking.domain.ServiceType type) {
        if (!size.fitsOn(type)) {
            throw new IllegalArgumentException("A " + size.name().toLowerCase() + " parcel cannot be sent by "
                    + type.name().toLowerCase().replace('_', ' '));
        }
        if (weightKg.compareTo(size.maxWeightKg()) > 0) {
            throw new IllegalArgumentException("A " + size.name().toLowerCase() + " parcel can weigh at most "
                    + size.maxWeightKg().stripTrailingZeros().toPlainString() + " kg");
        }
    }
}
