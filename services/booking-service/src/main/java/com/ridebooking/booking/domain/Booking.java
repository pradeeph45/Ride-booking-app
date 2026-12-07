package com.ridebooking.booking.domain;

import com.ridebooking.booking.application.FareQuote;
import jakarta.persistence.AttributeOverride;
import jakarta.persistence.AttributeOverrides;
import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Aggregate root for one ride request. All state changes go through the methods below, which enforce
 * the {@link BookingStatus} rules and who may perform each step. {@code @Version} makes concurrent
 * changes safe: if two drivers accept at once, the database lets exactly one commit succeed.
 */
@Entity
@Table(name = "bookings")
public class Booking {

    @Id
    @Column(columnDefinition = "BINARY(16)")
    private UUID id;

    @Column(name = "rider_id", nullable = false, updatable = false, columnDefinition = "BINARY(16)")
    private UUID riderId;

    @Column(name = "driver_id", columnDefinition = "BINARY(16)")
    private UUID driverId;

    @Enumerated(EnumType.STRING)
    @Column(name = "service_type", nullable = false, updatable = false, length = 20)
    private ServiceType serviceType;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private BookingStatus status;

    @Embedded
    @AttributeOverrides({
            @AttributeOverride(name = "lat", column = @Column(name = "pickup_lat", nullable = false, updatable = false)),
            @AttributeOverride(name = "lng", column = @Column(name = "pickup_lng", nullable = false, updatable = false)),
            @AttributeOverride(name = "address", column = @Column(name = "pickup_address", updatable = false))})
    private Place pickup;

    @Embedded
    @AttributeOverrides({
            @AttributeOverride(name = "lat", column = @Column(name = "drop_lat", nullable = false, updatable = false)),
            @AttributeOverride(name = "lng", column = @Column(name = "drop_lng", nullable = false, updatable = false)),
            @AttributeOverride(name = "address", column = @Column(name = "drop_address", updatable = false))})
    private Place drop;

    @Column(name = "distance_km", nullable = false, updatable = false, precision = 8, scale = 2)
    private BigDecimal distanceKm;

    @Column(name = "estimated_minutes", nullable = false, updatable = false)
    private int estimatedMinutes;

    @Column(name = "estimated_fare", nullable = false, updatable = false, precision = 10, scale = 2)
    private BigDecimal estimatedFare;

    @Column(name = "final_fare", precision = 10, scale = 2)
    private BigDecimal finalFare;

    /** Set when the trip completes. Null actual figures mean the fare was not metered. */
    @Column(name = "actual_distance_km", precision = 8, scale = 2)
    private BigDecimal actualDistanceKm;

    @Column(name = "actual_minutes")
    private Integer actualMinutes;

    @Enumerated(EnumType.STRING)
    @Column(name = "fare_source", length = 10)
    private FareSource fareSource;

    @Column(nullable = false, updatable = false, length = 3)
    private String currency;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** Client-chosen key making a create request safe to retry; unique per rider. Null when the client sent none. */
    @Column(name = "idempotency_key", updatable = false, length = 64)
    private String idempotencyKey;

    /** Digest of the original request, to tell a genuine retry from a reused key with a different request. */
    @Column(name = "request_fingerprint", updatable = false, length = 64)
    private String requestFingerprint;

    /** Matching will not try this ride again before this time (set after a failed search or an unanswered offer). */
    @Column(name = "dispatch_after")
    private Instant dispatchAfter;

    /** When a driver was assigned; the cancellation grace period counts from here. */
    @Column(name = "matched_at")
    private Instant matchedAt;

    /** When the driver reached the pickup; the no-show waiting time counts from here. */
    @Column(name = "arrived_at")
    private Instant arrivedAt;

    /** What the rider owes for cancelling (set only when they cancelled after a driver was committed). */
    @Column(name = "cancellation_fee", precision = 10, scale = 2)
    private BigDecimal cancellationFee;

    /** The pickup time the rider asked for; null for a ride requested now. */
    @Column(name = "scheduled_for")
    private Instant scheduledFor;

    /** When the search for a driver starts (scheduled rides only); the "no driver found" window counts from here. */
    @Column(name = "search_started_at")
    private Instant searchStartedAt;

    /** When the trip was completed; earnings are counted by this date. */
    @Column(name = "completed_at")
    private Instant completedAt;

    /** The payout that paid the driver for this trip; null until they cash out. Set only by the payout service. */
    @Column(name = "payout_id", columnDefinition = "BINARY(16)", insertable = false, updatable = false)
    private UUID payoutId;

    /** True for a parcel delivery (the details live in ParcelDetails). Fixed at creation. */
    @Column(name = "is_parcel", nullable = false, updatable = false)
    private boolean parcel;

    /** The surge multiplier that was in the quoted fare (1.00 = none). */
    @Column(name = "surge_multiplier", nullable = false, updatable = false, precision = 4, scale = 2)
    private BigDecimal surgeMultiplier = new BigDecimal("1.00");

    /** The rider agreed to share the car with others going the same way. Fixed at creation. */
    @Column(name = "pool_requested", nullable = false, updatable = false)
    private boolean poolRequested;

    /** Riders in the same car share this id. Set when a driver accepts a shared ride; cleared if that driver gives it up. */
    @Column(name = "pool_group_id", columnDefinition = "BINARY(16)")
    private UUID poolGroupId;

    @Version
    private long version;

    protected Booking() {
        // for JPA
    }

    public static Booking request(UUID riderId, ServiceType type, Place pickup, Place drop,
                                  FareQuote quote, Instant now) {
        return request(riderId, type, pickup, drop, quote, now, null, null);
    }

    public static Booking request(UUID riderId, ServiceType type, Place pickup, Place drop,
                                  FareQuote quote, Instant now, String idempotencyKey, String requestFingerprint) {
        return request(riderId, type, pickup, drop, quote, now, idempotencyKey, requestFingerprint, null, null);
    }

    /**
     * @param scheduledFor the requested pickup time, or null for a ride now
     * @param searchStart  when matching should begin for a scheduled ride (ignored when scheduledFor is null)
     */
    public static Booking request(UUID riderId, ServiceType type, Place pickup, Place drop,
                                  FareQuote quote, Instant now, String idempotencyKey, String requestFingerprint,
                                  Instant scheduledFor, Instant searchStart) {
        Booking b = new Booking();
        b.idempotencyKey = idempotencyKey;
        b.requestFingerprint = requestFingerprint;
        b.id = UUID.randomUUID();
        b.riderId = riderId;
        b.serviceType = type;
        b.status = BookingStatus.REQUESTED;
        b.pickup = pickup;
        b.drop = drop;
        b.distanceKm = quote.distanceKm();
        b.estimatedMinutes = quote.estimatedMinutes();
        b.estimatedFare = quote.fare();
        b.currency = quote.currency();
        b.surgeMultiplier = quote.surgeMultiplier();
        b.createdAt = now;
        b.updatedAt = now;
        b.dispatchAfter = now;
        if (scheduledFor != null) {
            b.scheduledFor = scheduledFor;
            b.searchStartedAt = searchStart;
            b.dispatchAfter = searchStart; // matching leaves the ride alone until then
        }
        return b;
    }

    /**
     * Moves a scheduled ride to a new pickup time. Only the owner may, and only while no driver has it. Matching is held
     * off until the new search start.
     */
    public void reschedule(UUID rider, Instant newPickup, Instant searchStart, Instant now) {
        if (!riderId.equals(rider)) {
            throw new BookingAccessDeniedException("Not your booking");
        }
        if (scheduledFor == null || status != BookingStatus.REQUESTED) {
            throw new RescheduleNotAllowedException();
        }
        this.scheduledFor = newPickup;
        this.searchStartedAt = searchStart;
        this.dispatchAfter = searchStart;
        this.updatedAt = now;
    }

    /** Marks a brand-new booking as a shared ride. Call before it is first saved. */
    public Booking markPooled() {
        this.poolRequested = true;
        return this;
    }

    /** Puts this ride in a car group (done when the driver accepts a shared ride). */
    public void joinPool(UUID groupId) {
        this.poolGroupId = groupId;
    }

    /** Marks a brand-new booking as a parcel delivery. Call before it is first saved. */
    public Booking markParcel() {
        this.parcel = true;
        return this;
    }

    /**
     * A driver takes the booking. Fails if another driver already has it, so two drivers cannot both win.
     * Retry-safe: if THIS driver already holds the booking, repeating the call changes nothing.
     *
     * @return true if the booking changed, false if the call was a repeat of something already done
     */
    public boolean assignDriver(UUID driver, Instant now) {
        if (driver.equals(riderId)) {
            throw new BookingAccessDeniedException("You cannot drive your own booking");
        }
        if (driver.equals(driverId) && status != BookingStatus.CANCELLED) {
            return false; // a retry of my own accept (even a late one, once the trip has moved on)
        }
        moveTo(BookingStatus.MATCHED, now);
        this.driverId = driver;
        this.matchedAt = now;
        return true;
    }

    public boolean driverArrived(UUID driver, Instant now) {
        requireAssignedDriver(driver);
        boolean changed = moveToUnlessAlready(BookingStatus.ARRIVED, now);
        if (changed) {
            this.arrivedAt = now;
        }
        return changed;
    }

    /**
     * The assigned driver gives the ride up (before the trip starts). The ride goes back to REQUESTED with no driver
     * and is eligible for matching straight away. The rider is never charged for this.
     * Not retry-safe on its own: after it succeeds the caller is no longer the driver (the service handles a repeat).
     */
    public boolean cancelByDriver(UUID driver, Instant now) {
        requireAssignedDriver(driver);
        moveTo(BookingStatus.REQUESTED, now); // only MATCHED and ARRIVED may go back; anything else is refused
        this.driverId = null;
        this.poolGroupId = null; // back to matching on its own; the other riders keep their driver
        this.matchedAt = null;
        this.arrivedAt = null;
        this.dispatchAfter = now;
        return true;
    }

    /**
     * The driver waited at the pickup and the rider never came. The waiting-time rule is checked by the caller
     * (it needs the configured wait). Retry-safe; the fee is set only by the call that really changes the status.
     */
    public boolean markNoShow(UUID driver, Instant now, BigDecimal fee) {
        requireAssignedDriver(driver);
        boolean changed = moveToUnlessAlready(BookingStatus.NO_SHOW, now);
        if (changed && fee != null && fee.signum() > 0) {
            this.cancellationFee = fee;
        }
        return changed;
    }

    public boolean start(UUID driver, Instant now) {
        requireAssignedDriver(driver);
        return moveToUnlessAlready(BookingStatus.STARTED, now);
    }

    /** Completes the trip at the quoted fare (no trip data to meter from). */
    public boolean complete(UUID driver, Instant now) {
        return complete(driver, now, null, null, null, null);
    }

    /**
     * Completes the trip. With a metered figure the final fare is what was actually driven; without one the quoted
     * estimate stands. Retry-safe: completing a completed trip changes nothing, including the fare.
     */
    public boolean complete(UUID driver, Instant now, BigDecimal fare, BigDecimal actualKm, Integer actualMin, FareSource source) {
        requireAssignedDriver(driver);
        boolean changed = moveToUnlessAlready(BookingStatus.COMPLETED, now);
        if (changed) {
            boolean metered = source == FareSource.METERED && fare != null;
            this.completedAt = now;
            this.finalFare = metered ? fare : estimatedFare;
            this.fareSource = metered ? FareSource.METERED : FareSource.ESTIMATE;
            this.actualDistanceKm = metered ? actualKm : null;
            this.actualMinutes = metered ? actualMin : null;
        }
        return changed;
    }

    /** Retry-safe: cancelling something already cancelled is a no-op. The owner check still applies first. */
    public boolean cancelByRider(UUID rider, Instant now) {
        return cancelByRider(rider, now, BigDecimal.ZERO);
    }

    /** As above, recording the fee the rider owes. The fee is set only by the call that really cancels; a repeat never changes it. */
    public boolean cancelByRider(UUID rider, Instant now, BigDecimal fee) {
        if (!riderId.equals(rider)) {
            throw new BookingAccessDeniedException("Not your booking");
        }
        boolean changed = moveToUnlessAlready(BookingStatus.CANCELLED, now);
        if (changed && fee != null && fee.signum() > 0) {
            this.cancellationFee = fee;
        }
        return changed;
    }

    /** The search window ran out with no driver. Retry-safe; only possible while still REQUESTED. */
    public boolean expire(Instant now) {
        return moveToUnlessAlready(BookingStatus.EXPIRED, now);
    }

    private void requireAssignedDriver(UUID driver) {
        if (driverId == null || !driverId.equals(driver)) {
            throw new BookingAccessDeniedException("You are not the driver of this booking");
        }
    }

    /** Moves to {@code next}; if already there, does nothing (a retry). Returns whether anything changed. */
    private boolean moveToUnlessAlready(BookingStatus next, Instant now) {
        if (status == next) {
            return false;
        }
        moveTo(next, now);
        return true;
    }

    private void moveTo(BookingStatus next, Instant now) {
        if (!status.canMoveTo(next)) {
            throw new InvalidBookingTransitionException(status, next);
        }
        this.status = next;
        this.updatedAt = now;
    }

    /** Used after a search finds nobody: wait a little before looking again. */
    public void deferDispatchUntil(Instant when) {
        this.dispatchAfter = when;
    }

    public boolean involves(UUID userId) {
        return riderId.equals(userId) || userId.equals(driverId);
    }

    public UUID getId() { return id; }
    public UUID getRiderId() { return riderId; }
    public UUID getDriverId() { return driverId; }
    public Instant getCompletedAt() { return completedAt; }
    public UUID getPayoutId() { return payoutId; }
    public ServiceType getServiceType() { return serviceType; }
    public BookingStatus getStatus() { return status; }
    public Place getPickup() { return pickup; }
    public Place getDrop() { return drop; }
    public BigDecimal getDistanceKm() { return distanceKm; }
    public int getEstimatedMinutes() { return estimatedMinutes; }
    public BigDecimal getEstimatedFare() { return estimatedFare; }
    public BigDecimal getFinalFare() { return finalFare; }
    public BigDecimal getActualDistanceKm() { return actualDistanceKm; }
    public Integer getActualMinutes() { return actualMinutes; }
    public FareSource getFareSource() { return fareSource; }
    public String getCurrency() { return currency; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public Instant getMatchedAt() { return matchedAt; }
    public Instant getArrivedAt() { return arrivedAt; }
    public BigDecimal getCancellationFee() { return cancellationFee; }
    public boolean isParcel() { return parcel; }
    public boolean isPoolRequested() { return poolRequested; }
    public UUID getPoolGroupId() { return poolGroupId; }
    public BigDecimal getSurgeMultiplier() { return surgeMultiplier; }
    public Instant getScheduledFor() { return scheduledFor; }
    public Instant getSearchStartedAt() { return searchStartedAt; }
    public Instant getDispatchAfter() { return dispatchAfter; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public String getRequestFingerprint() { return requestFingerprint; }
}
