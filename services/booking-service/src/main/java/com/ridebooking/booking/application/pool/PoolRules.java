package com.ridebooking.booking.application.pool;

import com.ridebooking.booking.application.PoolProperties;
import com.ridebooking.booking.domain.Booking;
import com.ridebooking.booking.domain.Place;

/** Whether two rides are close enough to share a car. Pure geometry, no I/O. */
public final class PoolRules {

    private static final double EARTH_RADIUS_KM = 6371.0088;

    private PoolRules() {}

    public static boolean compatible(Booking a, Booking b, PoolProperties p) {
        return a.getServiceType() == b.getServiceType()
                && km(a.getPickup(), b.getPickup()) <= p.pickupRadiusKm()
                && km(a.getDrop(), b.getDrop()) <= p.dropRadiusKm();
    }

    /** Straight-line (haversine) distance in kilometres. */
    public static double km(Place a, Place b) {
        double dLat = Math.toRadians(b.lat() - a.lat());
        double dLng = Math.toRadians(b.lng() - a.lng());
        double h = Math.pow(Math.sin(dLat / 2), 2)
                + Math.cos(Math.toRadians(a.lat())) * Math.cos(Math.toRadians(b.lat())) * Math.pow(Math.sin(dLng / 2), 2);
        return 2 * EARTH_RADIUS_KM * Math.asin(Math.sqrt(h));
    }
}
