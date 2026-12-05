package com.ridebooking.booking.application;

import com.ridebooking.booking.domain.Place;
import com.ridebooking.booking.domain.ServiceType;
import java.math.BigDecimal;
import java.time.Instant;

/**
 * Everything the rider chose when booking. Only what the rider can decide is here: the price, the status and the
 * identity all come from the server.
 *
 * @param idempotencyKey optional; makes a retry return the booking already made
 * @param scheduledFor   pickup time for a ride booked in advance, or null for now
 * @param parcel         what is being delivered, or null for a passenger ride
 * @param pool           the rider is happy to share the car with others going the same way, for a lower fare
 * @param expectedFare   the fare the rider saw; if the real fare is now higher the booking is refused so they can re-confirm
 */
public record NewBooking(ServiceType type, Place pickup, Place drop, String idempotencyKey, Instant scheduledFor,
                         ParcelOrder parcel, boolean pool, BigDecimal expectedFare) {}
