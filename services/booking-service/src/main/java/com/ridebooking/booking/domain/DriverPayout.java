package com.ridebooking.booking.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** One cash-out by a driver. The amounts are frozen when it is requested, so later commission changes do not alter it. */
@Entity
@Table(name = "driver_payouts")
public class DriverPayout {

    public enum Status { REQUESTED, PAID }

    @Id
    @Column(columnDefinition = "BINARY(16)")
    private UUID id;

    @Column(name = "driver_id", nullable = false, updatable = false, columnDefinition = "BINARY(16)")
    private UUID driverId;

    @Column(nullable = false, updatable = false)
    private int trips;

    @Column(nullable = false, updatable = false, precision = 12, scale = 2)
    private BigDecimal gross;

    @Column(nullable = false, updatable = false, precision = 12, scale = 2)
    private BigDecimal commission;

    @Column(nullable = false, updatable = false, precision = 12, scale = 2)
    private BigDecimal net;

    @Column(nullable = false, updatable = false, length = 3, columnDefinition = "CHAR(3)")
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private Status status = Status.REQUESTED;

    @Column(name = "requested_at", nullable = false, updatable = false)
    private Instant requestedAt;

    @Column(name = "paid_at")
    private Instant paidAt;

    protected DriverPayout() {
    }

    public DriverPayout(UUID driverId, int trips, BigDecimal gross, BigDecimal commission, BigDecimal net,
                        String currency, Instant now) {
        this.id = UUID.randomUUID();
        this.driverId = driverId;
        this.trips = trips;
        this.gross = gross;
        this.commission = commission;
        this.net = net;
        this.currency = currency;
        this.requestedAt = now;
    }

    public UUID getId() { return id; }
    public UUID getDriverId() { return driverId; }
    public int getTrips() { return trips; }
    public BigDecimal getGross() { return gross; }
    public BigDecimal getCommission() { return commission; }
    public BigDecimal getNet() { return net; }
    public String getCurrency() { return currency; }
    public Status getStatus() { return status; }
    public Instant getRequestedAt() { return requestedAt; }
    public Instant getPaidAt() { return paidAt; }
}
