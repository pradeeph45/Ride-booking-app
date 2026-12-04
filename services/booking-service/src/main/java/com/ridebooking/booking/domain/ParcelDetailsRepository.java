package com.ridebooking.booking.domain;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ParcelDetailsRepository extends JpaRepository<ParcelDetails, UUID> {

    /** Counts one wrong code. A single atomic UPDATE, so two simultaneous wrong guesses are both counted. */
    @Modifying
    @Query(value = "UPDATE parcel_details SET failed_attempts = failed_attempts + 1 WHERE booking_id = :id", nativeQuery = true)
    int recordFailedAttempt(@Param("id") UUID bookingId);

    /** The counter as the database has it right now (the entity may be stale within a transaction). */
    @Query(value = "SELECT failed_attempts FROM parcel_details WHERE booking_id = :id", nativeQuery = true)
    int failedAttempts(@Param("id") UUID bookingId);
}
