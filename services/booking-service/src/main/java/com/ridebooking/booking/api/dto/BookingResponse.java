package com.ridebooking.booking.api.dto;

import com.ridebooking.booking.domain.Booking;
import com.ridebooking.booking.domain.BookingStatus;
import com.ridebooking.booking.domain.FareSource;
import com.ridebooking.booking.domain.ServiceType;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * What the API shows about a booking. The rider's id is intentionally absent, so drivers browsing open
 * requests learn where to go but not who is asking.
 */
public record BookingResponse(
        UUID id, BookingStatus status, ServiceType serviceType, PlaceDto pickup, PlaceDto drop,
        BigDecimal distanceKm, int estimatedMinutes, BigDecimal estimatedFare, BigDecimal finalFare,
        String currency, UUID driverId, Instant createdAt, Instant updatedAt,
        BigDecimal actualDistanceKm, Integer actualMinutes, FareSource fareSource,
        BigDecimal cancellationFee, Instant scheduledFor, ParcelResponse parcel,
        boolean pooled, BigDecimal surgeMultiplier) {

    public static BookingResponse from(Booking b) {
        return from(b, null);
    }

    /** @param parcel the parcel as THIS viewer may see it (null for an ordinary ride) */
    public static BookingResponse from(Booking b, ParcelResponse parcel) {
        return new BookingResponse(b.getId(), b.getStatus(), b.getServiceType(), PlaceDto.from(b.getPickup()),
                PlaceDto.from(b.getDrop()), b.getDistanceKm(), b.getEstimatedMinutes(), b.getEstimatedFare(),
                b.getFinalFare(), b.getCurrency(), b.getDriverId(), b.getCreatedAt(), b.getUpdatedAt(),
                b.getActualDistanceKm(), b.getActualMinutes(), b.getFareSource(), b.getCancellationFee(),
                b.getScheduledFor(), parcel,
                b.isPoolRequested(), b.getSurgeMultiplier());
    }
}
