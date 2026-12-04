package com.ridebooking.booking.domain;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * The life of a booking. This table is the single source of truth for which moves are legal, so
 * no other code needs its own "if status == ..." rules.
 *
 * <pre>
 * REQUESTED -> MATCHED -> ARRIVED -> STARTED -> COMPLETED
 *     \           \          \
 *      +-----------+----------+--> CANCELLED   (rider, any time before the trip starts)
 *      +--> EXPIRED                            (no driver accepted in time; system only)
 *
 * MATCHED / ARRIVED --> REQUESTED   the driver cancelled: the ride goes back to matching with no driver
 * ARRIVED --> NO_SHOW               the driver waited and the rider never came
 * </pre>
 */
public enum BookingStatus {
    REQUESTED,
    MATCHED,
    ARRIVED,
    STARTED,
    COMPLETED,
    CANCELLED,
    /** No driver accepted within the search window. Set by the system, never by a user. */
    EXPIRED,
    /** The driver reached the pickup, waited the required time, and the rider never came. Set by the driver. */
    NO_SHOW;

    private static final Map<BookingStatus, Set<BookingStatus>> NEXT = new EnumMap<>(BookingStatus.class);

    static {
        NEXT.put(REQUESTED, EnumSet.of(MATCHED, CANCELLED, EXPIRED));
        NEXT.put(MATCHED, EnumSet.of(ARRIVED, CANCELLED, REQUESTED));
        NEXT.put(ARRIVED, EnumSet.of(STARTED, CANCELLED, REQUESTED, NO_SHOW));
        NEXT.put(STARTED, EnumSet.of(COMPLETED));
        NEXT.put(COMPLETED, EnumSet.noneOf(BookingStatus.class));
        NEXT.put(CANCELLED, EnumSet.noneOf(BookingStatus.class));
        NEXT.put(EXPIRED, EnumSet.noneOf(BookingStatus.class));
        NEXT.put(NO_SHOW, EnumSet.noneOf(BookingStatus.class));
    }

    public boolean canMoveTo(BookingStatus next) {
        return NEXT.get(this).contains(next);
    }

    public boolean isTerminal() {
        return NEXT.get(this).isEmpty();
    }
}
