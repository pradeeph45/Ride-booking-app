package com.ridebooking.booking.api.dto;

import com.ridebooking.booking.domain.Payment;
import com.ridebooking.booking.domain.PaymentKind;
import com.ridebooking.booking.domain.PaymentStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** A payment as an admin sees it: the rider's id is included, still nothing about a card. */
public record AdminPaymentResponse(UUID id, UUID bookingId, UUID riderId, PaymentKind kind, BigDecimal amount,
                                   BigDecimal refundedAmount, String currency, PaymentStatus status, int attempts,
                                   String reference, String failureReason, Instant createdAt, Instant updatedAt) {

    public static AdminPaymentResponse from(Payment p) {
        return new AdminPaymentResponse(p.getId(), p.getBookingId(), p.getRiderId(), p.getKind(), p.getAmount(),
                p.getRefundedAmount(), p.getCurrency(), p.getStatus(), p.getAttempts(), p.getProviderRef(),
                p.getFailureReason(), p.getCreatedAt(), p.getUpdatedAt());
    }
}
