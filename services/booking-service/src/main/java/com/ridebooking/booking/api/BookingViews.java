package com.ridebooking.booking.api;

import com.ridebooking.booking.api.dto.BookingResponse;
import com.ridebooking.booking.api.dto.ParcelResponse;
import com.ridebooking.booking.application.BookingService;
import com.ridebooking.booking.domain.Booking;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** Turns bookings into what ONE particular viewer may see (parcel contacts and the delivery code depend on who asks). */
@Component
public class BookingViews {

    private final BookingService service;

    public BookingViews(BookingService service) {
        this.service = service;
    }

    public BookingResponse of(UUID viewer, Booking booking) {
        return list(viewer, List.of(booking)).get(0);
    }

    public List<BookingResponse> list(UUID viewer, Collection<Booking> bookings) {
        var parcels = service.parcelsOf(bookings);
        return bookings.stream().map(b -> {
            var details = parcels.get(b.getId());
            ParcelResponse parcel = details == null ? null
                    : ParcelResponse.from(details, viewer, b.getRiderId(), b.getDriverId());
            return BookingResponse.from(b, parcel);
        }).toList();
    }
}
