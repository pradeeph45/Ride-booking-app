package com.ridebooking.booking.api.dto;

import com.ridebooking.booking.domain.CreditNote;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** The credit note the rider can keep for their records. */
public record CreditNoteResponse(String creditNoteNumber, String invoiceNumber, UUID bookingId, BigDecimal subtotal,
                                 BigDecimal taxRate, BigDecimal taxAmount, BigDecimal total, String currency, Instant issuedAt) {

    public static CreditNoteResponse from(CreditNote c) {
        return new CreditNoteResponse(c.getCreditNoteNumber(), c.getInvoiceNumber(), c.getBookingId(), c.getSubtotal(),
                c.getTaxRate(), c.getTaxAmount(), c.getTotal(), c.getCurrency(), c.getIssuedAt());
    }
}
