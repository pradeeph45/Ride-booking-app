package com.ridebooking.booking.application.surge;

import com.ridebooking.booking.application.matching.DriverDirectory;
import com.ridebooking.booking.domain.BookingRepository;
import com.ridebooking.booking.domain.Place;
import com.ridebooking.booking.domain.ServiceType;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

/**
 * Works out the current surge multiplier for a pickup. Anything that goes wrong (driver-service down, a database
 * hiccup) means NO surge: a price that is too low for a minute is better than failing every fare check.
 */
@Service
public class SurgeService {

    /** Setting this Redis key (e.g. {@code SET surge:disabled 1}) stops surge at once; deleting it brings surge back. */
    public static final String KILL_SWITCH = "surge:disabled";

    private static final Logger log = LoggerFactory.getLogger(SurgeService.class);
    private static final double KM_PER_DEGREE = 111.0;
    private static final int SUPPLY_LOOKUP_LIMIT = 100;
    /** Pickups are grouped into cells of about 1 km for the supply cache. */
    private static final double CELL_DEGREES = 0.01;

    private record Cell(ServiceType type, long latCell, long lngCell) {}

    private record Cached(int drivers, Instant at) {}

    private final SurgeProperties props;
    private final BookingRepository bookings;
    private final DriverDirectory directory;
    private final Clock clock;
    private final StringRedisTemplate redis;
    private final Map<Cell, Cached> supplyCache = new ConcurrentHashMap<>();

    public SurgeService(SurgeProperties props, BookingRepository bookings, DriverDirectory directory, Clock clock,
                        StringRedisTemplate redis) {
        this.props = props;
        this.bookings = bookings;
        this.directory = directory;
        this.clock = clock;
        this.redis = redis;
    }

    public BigDecimal multiplierFor(ServiceType type, Place pickup) {
        if (!props.enabled()) {
            return SurgePolicy.NONE;
        }
        try {
            if (Boolean.TRUE.equals(redis.hasKey(KILL_SWITCH))) {
                return SurgePolicy.NONE; // operations turned surge off without a deploy
            }
            int drivers = driversNear(type, pickup);
            int requests = openRequestsNear(type, pickup);
            BigDecimal m = SurgePolicy.multiplier(requests, drivers, props);
            if (m.compareTo(SurgePolicy.NONE) > 0) {
                log.info("Surge x{} at {},{} for {} ({} open requests, {} drivers)", m, pickup.lat(), pickup.lng(), type, requests, drivers);
            }
            return m;
        } catch (RuntimeException e) {
            log.warn("Could not work out surge for a pickup; pricing without it", e);
            return SurgePolicy.NONE;
        }
    }

    private int openRequestsNear(ServiceType type, Place pickup) {
        double dLat = props.demandRadiusKm() / KM_PER_DEGREE;
        double dLng = props.demandRadiusKm() / (KM_PER_DEGREE * Math.max(0.1, Math.cos(Math.toRadians(pickup.lat()))));
        Instant since = clock.instant().minus(props.demandWindow());
        return (int) Math.min(Integer.MAX_VALUE, bookings.countOpenRequestsIn(type, since,
                pickup.lat() - dLat, pickup.lat() + dLat, pickup.lng() - dLng, pickup.lng() + dLng));
    }

    private int driversNear(ServiceType type, Place pickup) {
        Cell cell = new Cell(type, Math.round(pickup.lat() / CELL_DEGREES), Math.round(pickup.lng() / CELL_DEGREES));
        Instant now = clock.instant();
        Cached cached = supplyCache.get(cell);
        if (cached != null && now.isBefore(cached.at().plus(props.supplyCacheTtl()))) {
            return cached.drivers();
        }
        int drivers = directory.nearby(type, pickup.lat(), pickup.lng(), props.supplyRadiusKm(), SUPPLY_LOOKUP_LIMIT).size();
        supplyCache.put(cell, new Cached(drivers, now));
        return drivers;
    }
}
