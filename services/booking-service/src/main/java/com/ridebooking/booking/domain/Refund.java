package com.ridebooking.booking.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Money returned to the rider for one payment (the whole amount or part of it). The row id is the idempotency key
 * sent to the provider, and (payment, caller key) is unique, so a retried request can never refund twice.
 */
@Entity
@Table(name = "refunds")
public class Refund {

    public static final int MAX_REASON = 200;

    @Id
    @Column(columnDefinition = "BINARY(16)")
    private UUID id;

    @Column(name = "payment_id", nullable = false, updatable = false, columnDefinition = "BINARY(16)")
    private UUID paymentId;

    @Column(name = "booking_id", nullable = false, updatable = false, columnDefinition = "BINARY(16)")
    private UUID bookingId;

    @Column(name = "rider_id", nullable = false, updatable = false, columnDefinition = "BINARY(16)")
    private UUID riderId;

    @Column(nullable = false, updatable = false, precision = 10, scale = 2)
    private BigDecimal amount;

    @Column(nullable = false, updatable = false, length = 3, columnDefinition = "CHAR(3)")
    private String currency;

    @Column(nullable = false, updatable = false, length = MAX_REASON)
    private String reason;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private RefundStatus status;

    @Column(name = "idempotency_key", nullable = false, updatable = false, length = 64)
    private String idempotencyKey;

    @Column(name = "provider_ref", length = 100)
    private String providerRef;

    @Column(name = "failure_reason", length = Payment.MAX_REASON)
    private String failureReason;

    @Column(name = "requested_by", nullable = false, updatable = false, columnDefinition = "BINARY(16)")
    private UUID requestedBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Refund() {
        // for JPA
    }

    public static Refund request(Payment payment, BigDecimal amount, String reason, String idempotencyKey, UUID admin, Instant now) {
        Refund r = new Refund();
        r.id = UUID.randomUUID();
        r.paymentId = payment.getId();
        r.bookingId = payment.getBookingId();
        r.riderId = payment.getRiderId();
        r.amount = amount;
        r.currency = payment.getCurrency();
        r.reason = reason.length() <= MAX_REASON ? reason : reason.substring(0, MAX_REASON);
        r.status = RefundStatus.PENDING;
        r.idempotencyKey = idempotencyKey;
        r.requestedBy = admin;
        r.createdAt = now;
        r.updatedAt = now;
        return r;
    }

    /** Final: a refund that already has an outcome never changes. @return whether this call changed it */
    public boolean succeeded(String reference, Instant now) {
        if (status != RefundStatus.PENDING) {
            return false;
        }
        status = RefundStatus.SUCCEEDED;
        providerRef = reference;
        updatedAt = now;
        return true;
    }

    /** @return whether this call changed it (the caller then gives the held-back money back to the payment) */
    public boolean failed(String why, Instant now) {
        if (status != RefundStatus.PENDING) {
            return false;
        }
        status = RefundStatus.FAILED;
        failureReason = why == null ? null : why.length() <= Payment.MAX_REASON ? why : why.substring(0, Payment.MAX_REASON);
        updatedAt = now;
        return true;
    }

    public UUID getId() { return id; }
    public UUID getPaymentId() { return paymentId; }
    public UUID getBookingId() { return bookingId; }
    public UUID getRiderId() { return riderId; }
    public BigDecimal getAmount() { return amount; }
    public String getCurrency() { return currency; }
    public String getReason() { return reason; }
    public RefundStatus getStatus() { return status; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public String getProviderRef() { return providerRef; }
    public String getFailureReason() { return failureReason; }
    public UUID getRequestedBy() { return requestedBy; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
