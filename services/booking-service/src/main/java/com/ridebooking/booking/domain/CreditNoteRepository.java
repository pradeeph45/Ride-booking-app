package com.ridebooking.booking.domain;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface CreditNoteRepository extends JpaRepository<CreditNote, UUID> {

    Optional<CreditNote> findByRefundId(UUID refundId);

    List<CreditNote> findByBookingIdOrderByIssuedAtAsc(UUID bookingId);

    /** Same idea as the invoice counter: the UPDATE holds the row until commit, so numbers never repeat or skip. */
    @Modifying
    @Query(value = "UPDATE credit_note_counter SET last_number = LAST_INSERT_ID(last_number + 1) WHERE id = 1", nativeQuery = true)
    void bumpCounter();

    @Query(value = "SELECT LAST_INSERT_ID()", nativeQuery = true)
    long lastInsertId();
}
