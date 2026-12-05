package com.ridebooking.booking.api.dto;

import com.ridebooking.booking.domain.ServiceType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

/** Deliberately has no fare, status or user fields: those are decided by the server, whatever the client sends. */
public record CreateBookingRequest(
        @NotNull ServiceType serviceType,
        @NotNull @Valid PlaceDto pickup,
        @NotNull @Valid PlaceDto drop,
        /** Optional: book for later. Omit for a ride now. */
        java.time.Instant scheduledFor,
        /** Optional: present = a parcel delivery (the serviceType is then the vehicle that carries it). */
        @Valid ParcelRequest parcel,
        /** Optional: share the car with others going the same way, for a lower fare. */
        Boolean pool,
        /** Optional: the fare the rider saw. If the fare is now higher the booking is refused (409 FARE_CHANGED). */
        @jakarta.validation.constraints.DecimalMin("0") java.math.BigDecimal expectedFare) {}
