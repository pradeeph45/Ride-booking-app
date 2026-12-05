package com.ridebooking.booking.api.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

public record FareEstimateRequest(@NotNull @Valid PlaceDto pickup, @NotNull @Valid PlaceDto drop,
                                 /** Optional: price a parcel of this size instead of a passenger ride. */
                                 com.ridebooking.booking.domain.ParcelSize parcelSize,
                                 /** Optional: price a shared ride (cheaper, shared with others going the same way). */
                                 Boolean pool) {}
