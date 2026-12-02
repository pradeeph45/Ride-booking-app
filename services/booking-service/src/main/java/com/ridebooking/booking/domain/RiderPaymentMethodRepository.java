package com.ridebooking.booking.domain;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RiderPaymentMethodRepository extends JpaRepository<RiderPaymentMethod, UUID> {
}
