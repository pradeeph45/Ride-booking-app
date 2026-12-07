package com.ridebooking.booking.application.notifications;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.springframework.boot.json.JsonParserFactory;

/**
 * What goes on the Kafka topic: ids, an amount and a type, nothing personal (no names, addresses or contact details).
 * Any consumer, now or later, can build whatever message it needs from this.
 */
public record BookingEvent(UUID eventId, Type type, UUID bookingId, UUID riderId, UUID driverId,
                           BigDecimal amount, String currency, String invoiceNumber, Instant occurredAt) {

    public enum Type {
        RIDE_MATCHED, DRIVER_ARRIVED, TRIP_STARTED, TRIP_COMPLETED, RIDE_CANCELLED, RIDE_EXPIRED,
        PAYMENT_SUCCEEDED, PAYMENT_FAILED, PAYMENT_REFUNDED, DRIVER_CANCELLED, RIDE_NO_SHOW,
        RIDE_SCHEDULED, SCHEDULED_SEARCH_STARTED, SCHEDULED_STILL_SEARCHING, SCHEDULED_NO_DRIVER, RIDE_RESCHEDULED,
        POOL_RIDER_JOINED, PARCEL_PICKED_UP, PARCEL_DELIVERED
    }

    public String toJson() {
        return String.format(Locale.ROOT,
                "{\"eventId\":\"%s\",\"type\":\"%s\",\"bookingId\":\"%s\",\"riderId\":\"%s\",\"driverId\":%s,"
                        + "\"amount\":%s,\"currency\":%s,\"invoiceNumber\":%s,\"occurredAt\":%d}",
                eventId, type, bookingId, riderId, quoted(driverId == null ? null : driverId.toString()),
                amount == null ? "null" : amount.toPlainString(), quoted(currency), quoted(invoiceNumber),
                occurredAt.toEpochMilli());
    }

    /** Only values we generate ourselves (ids, currency codes, invoice numbers) pass through here, so no escaping is needed. */
    private static String quoted(String s) {
        if (s == null) {
            return "null";
        }
        if (!s.matches("[A-Za-z0-9-]*")) {
            throw new IllegalArgumentException("Unexpected characters in event value");
        }
        return "\"" + s + "\"";
    }

    /** @return empty for anything that is not a well-formed event, so one bad message can never block the topic. */
    public static Optional<BookingEvent> parse(String json) {
        try {
            var m = JsonParserFactory.getJsonParser().parseMap(json);
            if (!(m.get("eventId") instanceof String id) || !(m.get("type") instanceof String type)
                    || !(m.get("bookingId") instanceof String booking) || !(m.get("riderId") instanceof String rider)
                    || !(m.get("occurredAt") instanceof Number at)) {
                return Optional.empty();
            }
            UUID driver = m.get("driverId") instanceof String d ? UUID.fromString(d) : null;
            BigDecimal amount = m.get("amount") instanceof Number n ? new BigDecimal(n.toString()) : null;
            String currency = m.get("currency") instanceof String c ? c : null;
            String invoice = m.get("invoiceNumber") instanceof String i ? i : null;
            return Optional.of(new BookingEvent(UUID.fromString(id), Type.valueOf(type), UUID.fromString(booking),
                    UUID.fromString(rider), driver, amount, currency, invoice, Instant.ofEpochMilli(at.longValue())));
        } catch (RuntimeException notAnEvent) {
            return Optional.empty();
        }
    }
}
