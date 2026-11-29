package com.ridebooking.booking.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.UUID;

/**
 * The receipt for a paid trip, frozen at the moment of payment: later changes to rates or tax do not rewrite it.
 * Fares are tax-inclusive, so the tax shown is the part of the total that is tax.
 */
@Entity
@Table(name = "invoices")
public class Invoice {

    @Id
    @Column(columnDefinition = "BINARY(16)")
    private UUID id;

    @Column(name = "booking_id", nullable = false, updatable = false, columnDefinition = "BINARY(16)")
    private UUID bookingId;

    @Column(name = "invoice_number", nullable = false, updatable = false, length = 30)
    private String invoiceNumber;

    @Column(name = "rider_id", nullable = false, updatable = false, columnDefinition = "BINARY(16)")
    private UUID riderId;

    @Column(name = "driver_id", nullable = false, updatable = false, columnDefinition = "BINARY(16)")
    private UUID driverId;

    @Enumerated(EnumType.STRING)
    @Column(name = "service_type", nullable = false, updatable = false, length = 20)
    private ServiceType serviceType;

    @Column(name = "distance_km", nullable = false, updatable = false, precision = 8, scale = 2)
    private BigDecimal distanceKm;

    @Column(nullable = false, updatable = false)
    private int minutes;

    @Enumerated(EnumType.STRING)
    @Column(name = "fare_source", nullable = false, updatable = false, length = 10)
    private FareSource fareSource;

    @Column(nullable = false, updatable = false, precision = 10, scale = 2)
    private BigDecimal subtotal;

    @Column(name = "tax_rate", nullable = false, updatable = false, precision = 5, scale = 4)
    private BigDecimal taxRate;

    @Column(name = "tax_amount", nullable = false, updatable = false, precision = 10, scale = 2)
    private BigDecimal taxAmount;

    @Column(nullable = false, updatable = false, precision = 10, scale = 2)
    private BigDecimal total;

    @Column(nullable = false, updatable = false, length = 3, columnDefinition = "CHAR(3)")
    private String currency;

    @Column(name = "issued_at", nullable = false, updatable = false)
    private Instant issuedAt;

    protected Invoice() {
        // for JPA
    }

    /** Splits a tax-inclusive total into subtotal and tax. The two always add back up to the total, to the paisa. */
    public static Invoice issue(String number, Booking booking, BigDecimal taxRate, Instant now) {
        BigDecimal total = booking.getFinalFare();
        BigDecimal subtotal = total.divide(BigDecimal.ONE.add(taxRate), 2, RoundingMode.HALF_UP);
        Invoice i = new Invoice();
        i.id = UUID.randomUUID();
        i.bookingId = booking.getId();
        i.invoiceNumber = number;
        i.riderId = booking.getRiderId();
        i.driverId = booking.getDriverId();
        i.serviceType = booking.getServiceType();
        boolean metered = booking.getFareSource() == FareSource.METERED && booking.getActualDistanceKm() != null;
        i.distanceKm = metered ? booking.getActualDistanceKm() : booking.getDistanceKm();
        i.minutes = metered && booking.getActualMinutes() != null ? booking.getActualMinutes() : booking.getEstimatedMinutes();
        i.fareSource = metered ? FareSource.METERED : FareSource.ESTIMATE;
        i.subtotal = subtotal;
        i.taxRate = taxRate;
        i.taxAmount = total.subtract(subtotal);
        i.total = total;
        i.currency = booking.getCurrency();
        i.issuedAt = now;
        return i;
    }

    public UUID getId() { return id; }
    public UUID getBookingId() { return bookingId; }
    public String getInvoiceNumber() { return invoiceNumber; }
    public UUID getRiderId() { return riderId; }
    public UUID getDriverId() { return driverId; }
    public ServiceType getServiceType() { return serviceType; }
    public BigDecimal getDistanceKm() { return distanceKm; }
    public int getMinutes() { return minutes; }
    public FareSource getFareSource() { return fareSource; }
    public BigDecimal getSubtotal() { return subtotal; }
    public BigDecimal getTaxRate() { return taxRate; }
    public BigDecimal getTaxAmount() { return taxAmount; }
    public BigDecimal getTotal() { return total; }
    public String getCurrency() { return currency; }
    public Instant getIssuedAt() { return issuedAt; }
}
