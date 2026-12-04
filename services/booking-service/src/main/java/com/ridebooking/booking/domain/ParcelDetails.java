package com.ridebooking.booking.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.UUID;

/**
 * What is being delivered, to whom, and the code that proves it arrived. The code is shown to the sender only (who
 * gives it to the receiver); the driver must type it in to complete the delivery.
 * The code is stored as typed because the sender must be able to read it back; it is worth nothing without the
 * parcel in the driver's hands, and wrong guesses are limited.
 */
@Entity
@Table(name = "parcel_details")
public class ParcelDetails {

    private static final SecureRandom RANDOM = new SecureRandom();

    @Id
    @Column(name = "booking_id", columnDefinition = "BINARY(16)")
    private UUID bookingId;

    @Column(name = "sender_name", nullable = false, updatable = false, length = 80)
    private String senderName;

    @Column(name = "sender_phone", nullable = false, updatable = false, length = 20)
    private String senderPhone;

    @Column(name = "receiver_name", nullable = false, updatable = false, length = 80)
    private String receiverName;

    @Column(name = "receiver_phone", nullable = false, updatable = false, length = 20)
    private String receiverPhone;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 10)
    private ParcelSize size;

    @Column(name = "weight_kg", nullable = false, updatable = false, precision = 5, scale = 2)
    private BigDecimal weightKg;

    @Column(nullable = false, updatable = false, length = 200)
    private String description;

    @Column(updatable = false, length = 255)
    private String notes;

    @Column(name = "delivery_code", nullable = false, updatable = false, length = 4, columnDefinition = "CHAR(4)")
    private String deliveryCode;

    /** Only ever changed by an atomic UPDATE (see ParcelDetailsRepository), never through this entity. */
    @Column(name = "failed_attempts", nullable = false, insertable = false, updatable = false)
    private int failedAttempts;

    protected ParcelDetails() {
        // for JPA
    }

    public static ParcelDetails create(UUID bookingId, String senderName, String senderPhone, String receiverName,
                                       String receiverPhone, ParcelSize size, BigDecimal weightKg, String description,
                                       String notes) {
        ParcelDetails p = new ParcelDetails();
        p.bookingId = bookingId;
        p.senderName = senderName;
        p.senderPhone = senderPhone;
        p.receiverName = receiverName;
        p.receiverPhone = receiverPhone;
        p.size = size;
        p.weightKg = weightKg;
        p.description = description;
        p.notes = notes == null || notes.isBlank() ? null : notes;
        p.deliveryCode = "%04d".formatted(RANDOM.nextInt(10_000));
        return p;
    }

    /** Compares without leaking, through timing, how many leading digits were right. */
    public boolean codeMatches(String entered) {
        if (entered == null) {
            return false;
        }
        return MessageDigest.isEqual(deliveryCode.getBytes(StandardCharsets.UTF_8),
                entered.trim().getBytes(StandardCharsets.UTF_8));
    }

    public boolean isLocked(int maxAttempts) {
        return failedAttempts >= maxAttempts;
    }

    public UUID getBookingId() { return bookingId; }
    public String getSenderName() { return senderName; }
    public String getSenderPhone() { return senderPhone; }
    public String getReceiverName() { return receiverName; }
    public String getReceiverPhone() { return receiverPhone; }
    public ParcelSize getSize() { return size; }
    public BigDecimal getWeightKg() { return weightKg; }
    public String getDescription() { return description; }
    public String getNotes() { return notes; }
    public String getDeliveryCode() { return deliveryCode; }
    public int getFailedAttempts() { return failedAttempts; }
}
