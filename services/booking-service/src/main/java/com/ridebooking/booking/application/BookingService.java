package com.ridebooking.booking.application;

import com.ridebooking.booking.application.matching.AfterTransaction;
import com.ridebooking.booking.application.matching.OfferCleanup;
import com.ridebooking.booking.application.metering.FareSettlement;
import com.ridebooking.booking.application.metering.TripMeter;
import com.ridebooking.booking.application.tracking.TrackingRegistry;
import com.ridebooking.booking.domain.Booking;
import com.ridebooking.booking.domain.BookingAccessDeniedException;
import com.ridebooking.booking.domain.BookingNotFoundException;
import com.ridebooking.booking.domain.BookingRepository;
import com.ridebooking.booking.domain.BookingStatus;
import com.ridebooking.booking.domain.BookingStatusChange;
import com.ridebooking.booking.domain.BookingStatusChangeRepository;
import com.ridebooking.booking.domain.FareSource;
import com.ridebooking.booking.domain.Place;
import com.ridebooking.booking.domain.ServiceType;
import jakarta.persistence.criteria.Predicate;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BiFunction;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Use cases for bookings. Who the caller is always comes from {@link CurrentUser} (the verified token);
 * rules about WHAT may happen live in the {@link Booking} aggregate.
 *
 * <p>Concurrency: every state change is a read-modify-write protected by the booking's @Version column.
 * If two requests change the same booking at once, the database lets one commit and the other fails with
 * an optimistic-locking error, which the API reports as 409. Nothing is held in memory, so this works
 * identically across many service instances.
 *
 * <p>Retries: creating a booking is idempotent per (rider, Idempotency-Key), and repeating a state change
 * that already happened is a no-op, so a client that never saw the response can safely try again.
 */
@Service
public class BookingService {

    private static final Logger log = LoggerFactory.getLogger(BookingService.class);
    static final int MAX_PAGE = 50;

    private final BookingRepository bookings;
    private final BookingStatusChangeRepository history;
    private final FareCalculator fares;
    private final Clock clock;
    private final TransactionTemplate tx;
    private final OfferCleanup offerCleanup;
    private final TrackingRegistry tracking;
    private final TripMeter meter;
    private final FareSettlement settlement;
    private final com.ridebooking.booking.application.payments.PaymentService payments;
    private final com.ridebooking.booking.application.notifications.EventOutbox events;
    private final CancellationProperties cancellation;
    private final com.ridebooking.booking.domain.RideOfferRepository offers;
    private final ScheduleProperties scheduling;
    private final ParcelProperties parcelRules;
    private final com.ridebooking.booking.domain.ParcelDetailsRepository parcels;
    private final DeliveryCodeGuard codeGuard;

    public BookingService(BookingRepository bookings, BookingStatusChangeRepository history,
                          FareCalculator fares, Clock clock, TransactionTemplate tx, OfferCleanup offerCleanup,
                          TrackingRegistry tracking, TripMeter meter, FareSettlement settlement,
                          com.ridebooking.booking.application.payments.PaymentService payments,
                          com.ridebooking.booking.application.notifications.EventOutbox events,
                          CancellationProperties cancellation,
                          com.ridebooking.booking.domain.RideOfferRepository offers,
                          ScheduleProperties scheduling, ParcelProperties parcelRules,
                          com.ridebooking.booking.domain.ParcelDetailsRepository parcels, DeliveryCodeGuard codeGuard) {
        this.bookings = bookings;
        this.history = history;
        this.fares = fares;
        this.clock = clock;
        this.tx = tx;
        this.offerCleanup = offerCleanup;
        this.tracking = tracking;
        this.meter = meter;
        this.settlement = settlement;
        this.payments = payments;
        this.events = events;
        this.cancellation = cancellation;
        this.offers = offers;
        this.scheduling = scheduling;
        this.parcelRules = parcelRules;
        this.parcels = parcels;
        this.codeGuard = codeGuard;
    }

    /** A price for every service type, so the rider can choose before booking. */
    public List<FareQuote> estimate(Place pickup, Place drop) {
        return estimate(pickup, drop, null);
    }

    /** With a parcel size: only the vehicles that can carry it, priced for that size. */
    public List<FareQuote> estimate(Place pickup, Place drop, com.ridebooking.booking.domain.ParcelSize parcelSize) {
        return Arrays.stream(ServiceType.values())
                .filter(type -> parcelSize == null || parcelSize.fitsOn(type))
                .map(type -> parcelSize == null ? fares.estimate(type, pickup, drop) : parcelQuote(type, pickup, drop, parcelSize))
                .toList();
    }

    /** A parcel costs the ride fare for the same trip times the size multiplier. Decided here, never by the client. */
    private FareQuote parcelQuote(ServiceType type, Place pickup, Place drop, com.ridebooking.booking.domain.ParcelSize size) {
        FareQuote ride = fares.estimate(type, pickup, drop);
        java.math.BigDecimal fare = ride.fare().multiply(parcelRules.multiplierFor(size))
                .setScale(2, java.math.RoundingMode.HALF_UP);
        return new FareQuote(type, ride.distanceKm(), ride.estimatedMinutes(), fare, ride.currency());
    }

    /** The parcel details of these bookings (only parcels are looked up), keyed by booking id. */
    @Transactional(readOnly = true)
    public java.util.Map<UUID, com.ridebooking.booking.domain.ParcelDetails> parcelsOf(java.util.Collection<Booking> list) {
        List<UUID> ids = list.stream().filter(Booking::isParcel).map(Booking::getId).toList();
        java.util.Map<UUID, com.ridebooking.booking.domain.ParcelDetails> byId = new java.util.HashMap<>();
        if (!ids.isEmpty()) {
            parcels.findAllById(ids).forEach(p -> byId.put(p.getBookingId(), p));
        }
        return byId;
    }

    /**
     * Creates a booking, or, when the same rider retries with the same Idempotency-Key, returns the one
     * already created. The unique index on (rider_id, idempotency_key) is the real guard: if two retries
     * race, one insert wins and the loser's insert fails. That failure poisons its transaction, so the
     * loser looks the winner's booking up again in a fresh transaction and returns it.
     *
     * @param idempotencyKey optional; without it every call creates a new booking
     */
    public CreateResult create(CurrentUser rider, ServiceType type, Place pickup, Place drop, String idempotencyKey) {
        return create(rider, type, pickup, drop, idempotencyKey, null);
    }

    /** @param scheduledFor the pickup time for a ride booked in advance, or null for a ride now */
    public CreateResult create(CurrentUser rider, ServiceType type, Place pickup, Place drop, String idempotencyKey,
                               Instant scheduledFor) {
        return create(rider, type, pickup, drop, idempotencyKey, scheduledFor, null);
    }

    /** @param parcel what is being delivered, or null for an ordinary passenger ride */
    public CreateResult create(CurrentUser rider, ServiceType type, Place pickup, Place drop, String idempotencyKey,
                               Instant scheduledFor, ParcelOrder parcel) {
        requireRole(rider, CurrentUser.Role.RIDER);
        if (parcel != null) {
            parcel.validateFor(type);
        }
        String key = IdempotencyKey.validated(idempotencyKey);
        if (scheduledFor != null) {
            validateSchedule(scheduledFor, clock.instant());
        }
        String fingerprint = key == null ? null : RequestFingerprint.of(type, pickup, drop, scheduledFor,
                parcel == null ? null : parcel.toString());
        try {
            return tx.execute(status -> createOnce(rider, type, pickup, drop, key, fingerprint, scheduledFor, parcel));
        } catch (DataIntegrityViolationException | ConcurrencyFailureException lostRace) {
            if (key == null) {
                throw lostRace; // nothing to deduplicate on: a genuine failure
            }
            return tx.execute(status -> replay(rider, key, fingerprint).orElseThrow(() -> lostRace));
        }
    }

    private void validateSchedule(Instant scheduledFor, Instant now) {
        if (scheduledFor.isBefore(now.plus(scheduling.minNotice()))) {
            throw new InvalidScheduleException("Scheduled rides must be booked at least "
                    + scheduling.minNotice().toMinutes() + " minutes ahead");
        }
        if (scheduledFor.isAfter(now.plus(scheduling.maxAhead()))) {
            throw new InvalidScheduleException("Rides can be scheduled at most "
                    + scheduling.maxAhead().toDays() + " days ahead");
        }
    }

    private CreateResult createOnce(CurrentUser rider, ServiceType type, Place pickup, Place drop,
                                    String key, String fingerprint, Instant scheduledFor, ParcelOrder parcel) {
        if (key != null) {
            Optional<CreateResult> existing = replay(rider, key, fingerprint);
            if (existing.isPresent()) {
                return existing.get();
            }
        }
        Instant now = clock.instant();
        // price is decided here, never trusted from the client
        FareQuote quote = parcel == null ? fares.estimate(type, pickup, drop) : parcelQuote(type, pickup, drop, parcel.size());
        Instant searchStart = scheduledFor == null ? null : scheduledFor.minus(scheduling.leadTime());
        Booking fresh = Booking.request(rider.id(), type, pickup, drop, quote, now, key, fingerprint,
                scheduledFor, searchStart);
        if (parcel != null) {
            fresh.markParcel(); // before the first save: the column is fixed once written
        }
        Booking booking = bookings.saveAndFlush(fresh);
        if (parcel != null) {
            parcels.save(com.ridebooking.booking.domain.ParcelDetails.create(booking.getId(), parcel.senderName(),
                    parcel.senderPhone(), parcel.receiverName(), parcel.receiverPhone(), parcel.size(), parcel.weightKg(),
                    parcel.description(), parcel.notes()));
        }
        history.save(BookingStatusChange.of(booking.getId(), null, BookingStatus.REQUESTED, rider.id(), now));
        return new CreateResult(booking, false);
    }

    private Optional<CreateResult> replay(CurrentUser rider, String key, String fingerprint) {
        return bookings.findByRiderIdAndIdempotencyKey(rider.id(), key).map(existing -> {
            if (!fingerprint.equals(existing.getRequestFingerprint())) {
                throw new IdempotencyKeyReusedException(); // same key, different request: a client bug, not a retry
            }
            return new CreateResult(existing, true);
        });
    }

    @Transactional(readOnly = true)
    public Booking get(UUID id, CurrentUser user) {
        Booking booking = bookings.findById(id).orElseThrow(BookingNotFoundException::new);
        if (!booking.involves(user.id())) {
            throw new BookingNotFoundException(); // same answer as "does not exist": no probing of other people's ids
        }
        return booking;
    }

    /** The caller's own bookings (as rider, or as driver), newest first, in keyset-paginated pages. */
    @Transactional(readOnly = true)
    public BookingPage history(CurrentUser user, BookingStatus status, String cursor, int limit) {
        int size = Math.max(1, Math.min(limit, MAX_PAGE));
        BookingCursor after = cursor == null || cursor.isBlank() ? null : BookingCursor.decode(cursor);
        String ownerColumn = user.role() == CurrentUser.Role.DRIVER ? "driverId" : "riderId";

        Specification<Booking> spec = (root, query, cb) -> {
            List<Predicate> where = new ArrayList<>();
            where.add(cb.equal(root.get(ownerColumn), user.id())); // always scoped to the caller
            if (status != null) {
                where.add(cb.equal(root.get("status"), status));
            }
            if (after != null) {
                where.add(cb.or(
                        cb.lessThan(root.get("createdAt"), after.createdAt()),
                        cb.and(cb.equal(root.get("createdAt"), after.createdAt()),
                                cb.lessThan(root.<UUID>get("id"), after.id()))));
            }
            return cb.and(where.toArray(new Predicate[0]));
        };

        // Ask for one extra row: if it exists there is a next page, without a COUNT query.
        List<Booking> rows = bookings.findBy(spec, q -> q
                .sortBy(Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id")))
                .limit(size + 1)
                .all());
        boolean more = rows.size() > size;
        List<Booking> items = more ? rows.subList(0, size) : rows;
        String next = more ? new BookingCursor(items.get(size - 1).getCreatedAt(), items.get(size - 1).getId()).encode() : null;
        return new BookingPage(List.copyOf(items), next);
    }

    @Transactional
    public Booking cancel(UUID id, CurrentUser rider) {
        Booking booking = bookings.findById(id).filter(b -> b.getRiderId().equals(rider.id()))
                .orElseThrow(BookingNotFoundException::new);
        offerCleanup.cancelPendingFor(id); // lock any live offer FIRST (offer, then booking: the same order accept uses)
        Booking cancelled = change(booking, rider.id(),
                (b, now) -> b.cancelByRider(rider.id(), now, CancellationPolicy.feeFor(b, now, cancellation)));
        if (cancelled.getCancellationFee() != null) {
            // charge the fee once the cancellation is really saved. Never throws; the rider can retry from the app.
            AfterTransaction.onCommit(() -> payments.collectAfterCompletion(id));
        }
        return cancelled;
    }

    /** What cancelling would cost the rider right now, so the app can warn before they confirm. Zero means free. */
    @Transactional(readOnly = true)
    public java.math.BigDecimal cancellationFeeQuote(UUID id, CurrentUser rider) {
        Booking booking = bookings.findById(id).filter(b -> b.getRiderId().equals(rider.id()))
                .orElseThrow(BookingNotFoundException::new);
        return CancellationPolicy.feeFor(booking, clock.instant(), cancellation);
    }

    @Transactional
    public Booking accept(UUID id, CurrentUser driver) {
        requireRole(driver, CurrentUser.Role.DRIVER);
        Booking booking = bookings.findById(id).orElseThrow(BookingNotFoundException::new);
        return change(booking, driver.id(), (b, now) -> b.assignDriver(driver.id(), now));
    }

    /**
     * The assigned driver gives the ride up before the trip starts. The ride goes straight back to matching (this
     * driver is never offered it again) and the rider is told, with no charge. Their accepted offer is released so a late
     * retry of "accept" cannot put them back on it. Repeating the call is a no-op while the ride still waits for a driver.
     */
    @Transactional
    public Booking driverCancel(UUID id, CurrentUser driver) {
        requireRole(driver, CurrentUser.Role.DRIVER);
        Booking booking = bookings.findById(id).orElseThrow(BookingNotFoundException::new);
        // the driver's own offer is locked FIRST (offer, then booking: the order accept and cancel use)
        com.ridebooking.booking.domain.RideOffer offer = offers.lockByBookingAndDriver(id, driver.id()).orElse(null);
        if (offer != null && offer.getStatus() == com.ridebooking.booking.domain.OfferStatus.RELEASED) {
            if (booking.getStatus() == BookingStatus.REQUESTED) {
                return booking; // a repeat of a cancellation that already happened
            }
            throw new BookingAccessDeniedException("You are not the driver of this booking"); // someone else has it now
        }
        UUID driverId = driver.id();
        Booking after = change(booking, driverId, (b, now) -> b.cancelByDriver(driverId, now));
        if (offer != null && offer.release(clock.instant())) {
            offers.save(offer);
        }
        events.driverCancelled(after);
        AfterTransaction.onCommit(() -> tracking.release(id, driverId));
        return after;
    }

    /**
     * The driver waited at the pickup for the full waiting time and the rider never came. Closes the ride and, if a
     * no-show fee is configured, charges the rider (never throws; they can retry from the app). Repeating is a no-op.
     */
    @Transactional
    public Booking noShow(UUID id, CurrentUser driver) {
        Booking marked = driverStep(id, driver, (b, now) -> {
            if (b.getStatus() == BookingStatus.ARRIVED) {
                Instant allowedAt = CancellationPolicy.noShowAllowedAt(b, cancellation);
                if (allowedAt == null || now.isBefore(allowedAt)) {
                    throw new com.ridebooking.booking.domain.NoShowNotAllowedException(allowedAt);
                }
            }
            return b.markNoShow(driver.id(), now, CancellationPolicy.noShowFee(b, cancellation));
        });
        if (marked.getCancellationFee() != null) {
            AfterTransaction.onCommit(() -> payments.collectAfterCompletion(id));
        }
        return marked;
    }

    @Transactional
    public Booking arrive(UUID id, CurrentUser driver) {
        return driverStep(id, driver, (b, now) -> b.driverArrived(driver.id(), now));
    }

    @Transactional
    public Booking start(UUID id, CurrentUser driver) {
        Booking started = driverStep(id, driver, (b, now) -> b.start(driver.id(), now));
        // after commit, like the tracking registry: the meter never runs for a trip that did not really start
        AfterTransaction.onCommit(() -> startMeter(started));
        return started;
    }

    /**
     * Ends the trip. The fare is what was actually driven when the trip meter has enough data, otherwise the quoted
     * estimate. Repeating the call changes nothing, including the fare.
     */
    @Transactional
    public Booking complete(UUID id, CurrentUser driver) {
        return complete(id, driver, null);
    }

    /**
     * @param deliveryCode required for a parcel: the code the receiver gives the driver. Parcels are charged the
     *                     quoted price (they are not metered), and the code is only checked by the call that really
     *                     completes the delivery, so a retry after success needs no code.
     */
    @Transactional
    public Booking complete(UUID id, CurrentUser driver, String deliveryCode) {
        Booking done = driverStep(id, driver, (b, now) -> {
            if (b.isParcel()) {
                if (b.getStatus() == BookingStatus.STARTED) {
                    codeGuard.verify(b.getId(), deliveryCode);
                }
                return b.complete(driver.id(), now);
            }
            Optional<MeteredFare> metered = settlement.settle(b, now);
            return metered
                    .map(m -> b.complete(driver.id(), now, m.fare(), m.distanceKm(), m.minutes(), FareSource.METERED))
                    .orElseGet(() -> b.complete(driver.id(), now));
        });
        AfterTransaction.onCommit(() -> meter.discard(id));
        // charge the rider once the fare is really saved. Safe to repeat: a paid trip is never charged again.
        AfterTransaction.onCommit(() -> payments.collectAfterCompletion(id));
        return done;
    }

    private void startMeter(Booking started) {
        try {
            meter.begin(started.getId(), started.getUpdatedAt());
        } catch (RuntimeException e) {
            log.warn("Could not start the trip meter for booking {}; it will be completed at the estimate", started.getId(), e);
        }
    }

    private Booking driverStep(UUID id, CurrentUser driver, BiFunction<Booking, Instant, Boolean> action) {
        requireRole(driver, CurrentUser.Role.DRIVER);
        Booking booking = bookings.findById(id)
                .filter(b -> driver.id().equals(b.getDriverId()))
                .orElseThrow(BookingNotFoundException::new); // someone else's trip looks like a missing one
        return change(booking, driver.id(), action);
    }

    /**
     * Applies a transition and records it in the audit trail, atomically with the booking update.
     * If the action reports no change (a retry of something already done) nothing is written at all.
     *
     * <p>LOCK ORDER MATTERS: the booking UPDATE is flushed BEFORE the history INSERT. The history row has a
     * foreign key to the booking, so inserting it first takes a shared lock on the booking row; two racing
     * transactions would then both hold a shared lock and both wait for an exclusive one, which is a
     * deadlock (MySQL aborts one with a 500). Updating first takes the exclusive lock up front, so racing
     * transactions simply queue, and the loser fails the version check with a clean 409.
     */
    /** Actor recorded in the audit trail for changes made by the system itself (all zeros: not a real user). */
    public static final UUID SYSTEM = new UUID(0L, 0L);

    /**
     * Closes a ride nobody accepted. Offer first, then booking (the lock order accept and cancel use). If the ride
     * is no longer waiting (accepted or cancelled a moment ago) nothing is changed, not even its offers.
     *
     * @return true if the ride was expired by this call
     */
    @Transactional
    public boolean expireIfUnmatched(UUID id, Instant cutoff) {
        offerCleanup.cancelPendingFor(id);
        Booking ride = bookings.lockForExpiry(id, cutoff).orElse(null);
        if (ride == null) {
            org.springframework.transaction.interceptor.TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
            return false;
        }
        change(ride, SYSTEM, (b, now) -> b.expire(now));
        return true;
    }

    private Booking change(Booking booking, UUID actorId, BiFunction<Booking, Instant, Boolean> action) {
        BookingStatus before = booking.getStatus();
        Instant now = clock.instant();
        if (!action.apply(booking, now)) {
            return booking; // a repeat: no write, no audit row
        }
        Booking saved = bookings.saveAndFlush(booking);
        history.save(BookingStatusChange.of(saved.getId(), before, saved.getStatus(), actorId, now));
        events.statusChanged(saved); // same transaction: the announcement exists if and only if the change committed
        // tell the live-tracking service once (and only if) the change is really committed
        AfterTransaction.onCommit(() -> tracking.publish(saved));
        return saved;
    }

    private static void requireRole(CurrentUser user, CurrentUser.Role required) {
        if (user.role() != required) {
            throw new BookingAccessDeniedException("Requires role " + required);
        }
    }
}
