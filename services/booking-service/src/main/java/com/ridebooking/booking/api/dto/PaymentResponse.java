package com.ridebooking.booking.api.dto;

import com.ridebooking.booking.domain.Payment;
import com.ridebooking.booking.domain.PaymentKind;
import com.ridebooking.booking.domain.PaymentStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** What the rider sees about a payment. Only the provider reference is shown, never anything about a card. */
public record PaymentResponse(UUID bookingId, BigDecimal amount, String currency, PaymentStatus status, int attempts,
                              String reference, String failureReason, Instant createdAt, Instant updatedAt,
                              PaymentKind kind, BigDecimal refundedAmount) {

    public static PaymentResponse from(Payment p) {
        return new PaymentResponse(p.getBookingId(), p.getAmount(), p.getCurrency(), p.getStatus(), p.getAttempts(),
                p.getProviderRef(), p.getFailureReason(), p.getCreatedAt(), p.getUpdatedAt(),
                p.getKind(), p.getRefundedAmount());
    }
}
