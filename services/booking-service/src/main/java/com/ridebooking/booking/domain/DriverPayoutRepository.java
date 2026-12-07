package com.ridebooking.booking.domain;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DriverPayoutRepository extends JpaRepository<DriverPayout, UUID> {

    /** Newest first. */
    List<DriverPayout> findTop50ByDriverIdOrderByRequestedAtDesc(UUID driverId);
}
