package com.ridebooking.booking.api.dto;

import jakarta.validation.constraints.NotNull;
import java.time.Instant;

/** The new pickup time for a scheduled ride (same limits as when booking). */
public record RescheduleRequest(@NotNull Instant scheduledFor) {}
