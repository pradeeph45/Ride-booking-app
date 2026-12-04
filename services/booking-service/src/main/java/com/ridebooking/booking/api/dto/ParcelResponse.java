package com.ridebooking.booking.api.dto;

import com.ridebooking.booking.domain.ParcelDetails;
import com.ridebooking.booking.domain.ParcelSize;
import java.math.BigDecimal;
import java.util.UUID;

/**
 * What the API shows about a parcel. Who may see what:
 * <ul>
 *   <li>anyone who can see the booking: size, weight, description;</li>
 *   <li>the rider and the assigned driver only: names, phone numbers and notes;</li>
 *   <li>the rider only: the delivery code (the driver must be told it by the receiver, never by the app).</li>
 * </ul>
 */
public record ParcelResponse(
        ParcelSize size, BigDecimal weightKg, String description,
        String senderName, String senderPhone, String receiverName, String receiverPhone, String notes,
        String deliveryCode, int failedCodeAttempts) {

    public static ParcelResponse from(ParcelDetails p, UUID viewer, UUID riderId, UUID driverId) {
        boolean isRider = viewer != null && viewer.equals(riderId);
        boolean isDriver = viewer != null && viewer.equals(driverId);
        boolean contacts = isRider || isDriver;
        return new ParcelResponse(p.getSize(), p.getWeightKg(), p.getDescription(),
                contacts ? p.getSenderName() : null, contacts ? p.getSenderPhone() : null,
                contacts ? p.getReceiverName() : null, contacts ? p.getReceiverPhone() : null,
                contacts ? p.getNotes() : null,
                isRider ? p.getDeliveryCode() : null,
                isRider ? p.getFailedAttempts() : 0);
    }
}
