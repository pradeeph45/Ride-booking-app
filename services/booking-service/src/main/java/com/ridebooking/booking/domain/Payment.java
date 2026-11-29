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
 * The charge for one completed trip. The unique booking id is the guard against charging a trip twice. Only the
 * provider reference is kept: no card or wallet details ever reach this service.
 */
@Entity
@Table(name = "payments")
public class Payment {

    public static final int MAX_REASON = 200;

    @Id
    @Column(columnDefinition = "BINARY(16)")
    private UUID id;

    @Column(name = "booking_id", nullable = false, updatable = false, columnDefinition = "BINARY(16)")
    private UUID bookingId;

    @Column(name = "rider_id", nullable = false, updatable = false, columnDefinition = "BINARY(16)")
    private UUID riderId;

    @Column(nullable = false, updatable = false, precision = 10, scale = 2)
    private BigDecimal amount;

    @Column(nullable = false, updatable = false, length = 3, columnDefinition = "CHAR(3)")
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private PaymentStatus status;

    @Column(nullable = false)
    private int attempts;

    @Column(name = "provider_ref", length = 100)
    private String providerRef;

    @Column(name = "failure_reason", length = MAX_REASON)
    private String failureReason;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Payment() {
        // for JPA
    }

    /** A charge for a completed trip, for exactly its final fare. */
    public static Payment forTrip(Booking booking, Instant now) {
        if (booking.getStatus() != BookingStatus.COMPLETED || booking.getFinalFare() == null) {
            throw new IllegalStateException("Only a completed trip can be paid for");
        }
        Payment p = new Payment();
        p.id = UUID.randomUUID();
        p.bookingId = booking.getId();
        p.riderId = booking.getRiderId();
        p.amount = booking.getFinalFare();
        p.currency = booking.getCurrency();
        p.status = PaymentStatus.PENDING;
        p.createdAt = now;
        p.updatedAt = now;
        return p;
    }

    /** Records a successful charge. A payment that already succeeded never changes again. */
    public void succeeded(String reference, Instant now) {
        if (status == PaymentStatus.SUCCEEDED) {
            return;
        }
        attempts++;
        status = PaymentStatus.SUCCEEDED;
        providerRef = reference;
        failureReason = null;
        updatedAt = now;
    }

    /** The provider said no (card declined, low balance...). The rider may try again. */
    public void declined(String reason, Instant now) {
        if (status == PaymentStatus.SUCCEEDED) {
            return;
        }
        attempts++;
        status = PaymentStatus.FAILED;
        failureReason = cut(reason);
        updatedAt = now;
    }

    /** The provider could not be reached, so we do not know whether it charged. Stays PENDING; a retry reuses the same key. */
    public void unknown(String reason, Instant now) {
        if (status == PaymentStatus.SUCCEEDED) {
            return;
        }
        attempts++;
        status = PaymentStatus.PENDING;
        failureReason = cut(reason);
        updatedAt = now;
    }

    private static String cut(String s) {
        if (s == null) {
            return null;
        }
        return s.length() <= MAX_REASON ? s : s.substring(0, MAX_REASON);
    }

    public boolean isSettled() {
        return status == PaymentStatus.SUCCEEDED;
    }

    public UUID getId() { return id; }
    public UUID getBookingId() { return bookingId; }
    public UUID getRiderId() { return riderId; }
    public BigDecimal getAmount() { return amount; }
    public String getCurrency() { return currency; }
    public PaymentStatus getStatus() { return status; }
    public int getAttempts() { return attempts; }
    public String getProviderRef() { return providerRef; }
    public String getFailureReason() { return failureReason; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
