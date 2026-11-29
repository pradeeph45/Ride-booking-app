package com.ridebooking.booking.domain;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface InvoiceRepository extends JpaRepository<Invoice, UUID> {

    Optional<Invoice> findByBookingId(UUID bookingId);

    /**
     * Takes the next invoice number. The UPDATE locks the counter row until this transaction ends, so two invoices
     * never share a number, and if the invoice is rolled back the number is returned.
     */
    @Modifying
    @Query(value = "UPDATE invoice_counter SET last_number = LAST_INSERT_ID(last_number + 1) WHERE id = 1", nativeQuery = true)
    void bumpCounter();

    /** The number taken by {@link #bumpCounter()} on this same connection. */
    @Query(value = "SELECT LAST_INSERT_ID()", nativeQuery = true)
    long lastInsertId();
}
