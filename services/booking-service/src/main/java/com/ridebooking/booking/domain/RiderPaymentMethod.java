package com.ridebooking.booking.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * A rider's saved payment method, held only as the payment provider's own references. We never see or store card
 * numbers. The customer is created by us (never supplied by the rider), and the payment method is recorded only after
 * we have checked with the provider that it really was attached to that customer.
 */
@Entity
@Table(name = "rider_payment_methods")
public class RiderPaymentMethod {

    @Id
    @Column(name = "rider_id", columnDefinition = "BINARY(16)")
    private UUID riderId;

    @Column(name = "provider_customer_id", nullable = false, updatable = false, length = 100)
    private String providerCustomerId;

    @Column(name = "provider_payment_method_id", length = 100)
    private String providerPaymentMethodId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected RiderPaymentMethod() {
        // for JPA
    }

    public static RiderPaymentMethod forCustomer(UUID riderId, String customerId, Instant now) {
        RiderPaymentMethod m = new RiderPaymentMethod();
        m.riderId = riderId;
        m.providerCustomerId = customerId;
        m.createdAt = now;
        m.updatedAt = now;
        return m;
    }

    public void attach(String paymentMethodId, Instant now) {
        this.providerPaymentMethodId = paymentMethodId;
        this.updatedAt = now;
    }

    public void detach(Instant now) {
        this.providerPaymentMethodId = null;
        this.updatedAt = now;
    }

    public boolean hasPaymentMethod() {
        return providerPaymentMethodId != null;
    }

    public UUID getRiderId() { return riderId; }
    public String getProviderCustomerId() { return providerCustomerId; }
    public String getProviderPaymentMethodId() { return providerPaymentMethodId; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
