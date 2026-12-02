package com.ridebooking.booking.api.dto;

import com.ridebooking.booking.domain.Refund;
import com.ridebooking.booking.domain.RefundStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** What is shown about a refund. Only the provider reference, never anything about a card; the admin's id is not exposed. */
public record RefundResponse(UUID id, UUID bookingId, BigDecimal amount, String currency, RefundStatus status,
                             String reason, String reference, String failureReason, Instant createdAt, Instant updatedAt) {

    public static RefundResponse from(Refund r) {
        return new RefundResponse(r.getId(), r.getBookingId(), r.getAmount(), r.getCurrency(), r.getStatus(), r.getReason(),
                r.getProviderRef(), r.getFailureReason(), r.getCreatedAt(), r.getUpdatedAt());
    }
}
