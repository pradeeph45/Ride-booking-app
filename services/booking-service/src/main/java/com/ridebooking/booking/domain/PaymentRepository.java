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

public interface PaymentRepository extends JpaRepository<Payment, UUID> {

    Optional<Payment> findByBookingId(UUID bookingId);

    /** Row lock: two attempts on the same trip (the automatic charge and a retry) record their results one at a time. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Payment p where p.bookingId = :bookingId")
    Optional<Payment> lockByBookingId(@Param("bookingId") UUID bookingId);

    List<Payment> findByBookingIdIn(java.util.Collection<UUID> bookingIds);

    List<Payment> findByRiderIdOrderByCreatedAtDesc(UUID riderId, Pageable page);

    /** Payments whose outcome was never learned: unchanged since {@code before}, and not yet tried too often. Oldest first. */
    @Query("select p from Payment p where p.status = :status and p.updatedAt < :before and p.createdAt > :notBefore"
            + " and p.attempts < :maxAttempts order by p.updatedAt asc")
    List<Payment> findStuck(@Param("status") PaymentStatus status, @Param("before") Instant before,
                            @Param("notBefore") Instant notBefore, @Param("maxAttempts") int maxAttempts, Pageable page);

    /** How many have been tried {@code maxAttempts} times and are still undecided: these need a person. */
    @Query("select count(p) from Payment p where p.status = :status and p.updatedAt < :before"
            + " and (p.attempts >= :maxAttempts or p.createdAt <= :notBefore)")
    int countNeedingAPerson(@Param("status") PaymentStatus status, @Param("before") Instant before,
                            @Param("notBefore") Instant notBefore, @Param("maxAttempts") int maxAttempts);

    /** Admin view: newest first, optionally one status. */
    @Query("select p from Payment p where (:status is null or p.status = :status) order by p.createdAt desc")
    List<Payment> findForAdmin(@Param("status") PaymentStatus status, Pageable page);
}
