package com.ridebooking.booking.domain;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BookingStatusChangeRepository extends JpaRepository<BookingStatusChange, UUID> {

    List<BookingStatusChange> findByBookingIdOrderByChangedAtAsc(UUID bookingId);

    /**
     * For each of these drivers, how many rides they gave up after taking them since {@code since}. A ride goes back to
     * REQUESTED only when its driver cancels, so those history rows ARE the driver cancellations. Drivers with none
     * are simply absent from the result.
     */
    @org.springframework.data.jpa.repository.Query("select c.actorId as actorId, count(c) as total from BookingStatusChange c "
            + "where c.actorId in :ids and c.toStatus = com.ridebooking.booking.domain.BookingStatus.REQUESTED "
            + "and c.fromStatus in (com.ridebooking.booking.domain.BookingStatus.MATCHED, com.ridebooking.booking.domain.BookingStatus.ARRIVED) "
            + "and c.changedAt > :since group by c.actorId")
    List<DriverCancellationCount> countDriverCancellations(
            @org.springframework.data.repository.query.Param("ids") java.util.Collection<UUID> ids,
            @org.springframework.data.repository.query.Param("since") java.time.Instant since);
}
