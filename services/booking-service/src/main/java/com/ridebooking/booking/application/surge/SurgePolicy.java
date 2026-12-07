package com.ridebooking.booking.application.surge;

import java.math.BigDecimal;

/** The tiers as a pure rule: requests per driver in, fare multiplier out. No I/O, so it is easy to test. */
public final class SurgePolicy {

    public static final BigDecimal NONE = new BigDecimal("1.00");

    private SurgePolicy() {}

    /**
     * @param openRequests rides waiting for a driver near the pickup
     * @param drivers      available drivers near the pickup
     */
    public static BigDecimal multiplier(int openRequests, int drivers, SurgeProperties p) {
        if (openRequests < p.minOpenRequests()) {
            return NONE; // too little demand to call it a surge
        }
        double ratio = (double) openRequests / Math.max(1, drivers); // no drivers at all counts as one, never a divide by zero
        BigDecimal m;
        if (ratio >= p.tier3Ratio()) {
            m = p.tier3Multiplier();
        } else if (ratio >= p.tier2Ratio()) {
            m = p.tier2Multiplier();
        } else if (ratio >= p.tier1Ratio()) {
            m = p.tier1Multiplier();
        } else {
            return NONE;
        }
        // a misconfigured tier can never DISCOUNT a fare, and never goes above the hard cap
        return m.max(NONE).min(p.maxMultiplier().max(NONE)).setScale(2, java.math.RoundingMode.HALF_UP);
    }
}
