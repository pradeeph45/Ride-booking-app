package com.ridebooking.booking.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.UUID;

/**
 * The tax document for money returned against an invoice, frozen when the refund succeeds. The refunded amount is
 * tax-inclusive (like fares), split with the tax rate the original invoice used, so the invoice and its credit notes
 * always agree. Subtotal plus tax equals the total, to the paisa.
 */
@Entity
@Table(name = "credit_notes")
public class CreditNote {

    @Id
    @Column(columnDefinition = "BINARY(16)")
    private UUID id;

    @Column(name = "credit_note_number", nullable = false, updatable = false, length = 30)
    private String creditNoteNumber;

    @Column(name = "invoice_id", nullable = false, updatable = false, columnDefinition = "BINARY(16)")
    private UUID invoiceId;

    @Column(name = "invoice_number", nullable = false, updatable = false, length = 30)
    private String invoiceNumber;

    @Column(name = "booking_id", nullable = false, updatable = false, columnDefinition = "BINARY(16)")
    private UUID bookingId;

    @Column(name = "refund_id", nullable = false, updatable = false, columnDefinition = "BINARY(16)")
    private UUID refundId;

    @Column(name = "rider_id", nullable = false, updatable = false, columnDefinition = "BINARY(16)")
    private UUID riderId;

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

    protected CreditNote() {
        // for JPA
    }

    public static CreditNote issue(String number, Invoice invoice, Refund refund, Instant now) {
        BigDecimal total = refund.getAmount();
        BigDecimal subtotal = total.divide(BigDecimal.ONE.add(invoice.getTaxRate()), 2, RoundingMode.HALF_UP);
        CreditNote c = new CreditNote();
        c.id = UUID.randomUUID();
        c.creditNoteNumber = number;
        c.invoiceId = invoice.getId();
        c.invoiceNumber = invoice.getInvoiceNumber();
        c.bookingId = invoice.getBookingId();
        c.refundId = refund.getId();
        c.riderId = invoice.getRiderId();
        c.subtotal = subtotal;
        c.taxRate = invoice.getTaxRate();
        c.taxAmount = total.subtract(subtotal);
        c.total = total;
        c.currency = invoice.getCurrency();
        c.issuedAt = now;
        return c;
    }

    public UUID getId() { return id; }
    public String getCreditNoteNumber() { return creditNoteNumber; }
    public UUID getInvoiceId() { return invoiceId; }
    public String getInvoiceNumber() { return invoiceNumber; }
    public UUID getBookingId() { return bookingId; }
    public UUID getRefundId() { return refundId; }
    public UUID getRiderId() { return riderId; }
    public BigDecimal getSubtotal() { return subtotal; }
    public BigDecimal getTaxRate() { return taxRate; }
    public BigDecimal getTaxAmount() { return taxAmount; }
    public BigDecimal getTotal() { return total; }
    public String getCurrency() { return currency; }
    public Instant getIssuedAt() { return issuedAt; }
}
