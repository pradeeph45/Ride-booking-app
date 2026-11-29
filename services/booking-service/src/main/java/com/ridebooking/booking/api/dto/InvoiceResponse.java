package com.ridebooking.booking.api.dto;

import com.ridebooking.booking.domain.FareSource;
import com.ridebooking.booking.domain.Invoice;
import com.ridebooking.booking.domain.ServiceType;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** The receipt. The driver is deliberately not identified here. */
public record InvoiceResponse(String invoiceNumber, UUID bookingId, ServiceType serviceType, BigDecimal distanceKm,
                              int minutes, FareSource fareSource, BigDecimal subtotal, BigDecimal taxRate,
                              BigDecimal taxAmount, BigDecimal total, String currency, Instant issuedAt) {

    public static InvoiceResponse from(Invoice i) {
        return new InvoiceResponse(i.getInvoiceNumber(), i.getBookingId(), i.getServiceType(), i.getDistanceKm(),
                i.getMinutes(), i.getFareSource(), i.getSubtotal(), i.getTaxRate(), i.getTaxAmount(), i.getTotal(),
                i.getCurrency(), i.getIssuedAt());
    }
}
