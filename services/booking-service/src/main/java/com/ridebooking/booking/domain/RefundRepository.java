package com.ridebooking.booking.domain;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface RefundRepository extends JpaRepository<Refund, UUID> {

    Optional<Refund> findByPaymentIdAndIdempotencyKey(UUID paymentId, String idempotencyKey);

    List<Refund> findByBookingIdOrderByCreatedAtAsc(UUID bookingId);

    /** Refunds still undecided and unchanged since {@code before}, oldest first. */
    @Query("select r from Refund r where r.status = :status and r.updatedAt < :before and r.createdAt > :notBefore order by r.updatedAt asc")
    List<Refund> findStuck(@Param("status") RefundStatus status, @Param("before") Instant before,
                           @Param("notBefore") Instant notBefore, Pageable page);

    /** Undecided refunds too old to retry safely: a person has to check them with the provider. */
    @Query("select count(r) from Refund r where r.status = :status and r.updatedAt < :before and r.createdAt <= :notBefore")
    int countTooOld(@Param("status") RefundStatus status, @Param("before") Instant before, @Param("notBefore") Instant notBefore);

    /** Admin view: newest first, optionally one status. */
    @Query("select r from Refund r where (:status is null or r.status = :status) order by r.createdAt desc")
    List<Refund> findForAdmin(@Param("status") RefundStatus status, Pageable page);

    /** Locked while the provider's answer is written, so a retry and the original cannot both settle it. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from Refund r where r.id = :id")
    Optional<Refund> lockById(@Param("id") UUID id);
}
