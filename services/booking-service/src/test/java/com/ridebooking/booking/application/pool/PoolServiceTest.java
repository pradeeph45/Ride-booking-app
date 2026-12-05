package com.ridebooking.booking.application.pool;

import static org.assertj.core.api.Assertions.assertThat;

import com.ridebooking.booking.application.FareQuote;
import com.ridebooking.booking.application.PoolProperties;
import com.ridebooking.booking.domain.Booking;
import com.ridebooking.booking.domain.Place;
import com.ridebooking.booking.domain.ServiceType;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PoolServiceTest {

    static final Instant T = Instant.parse("2026-06-01T10:00:00Z");
    static final PoolProperties RULES = new PoolProperties(new BigDecimal("0.70"), 3, 1.0, 1.5);
    static final Place MG_ROAD = Place.of(12.9756, 77.6050, "MG Road");
    static final Place KORAMANGALA = Place.of(12.9352, 77.6245, "Koramangala");
    final UUID driver = UUID.randomUUID();
    final PoolService pools = new PoolService(null, RULES); // canJoin needs no repository

    private Booking ride(Place pickup, Place drop, ServiceType type, boolean pooled) {
        FareQuote quote = new FareQuote(type, new BigDecimal("6.40"), 16, new BigDecimal("100.00"), "INR");
        Booking b = Booking.request(UUID.randomUUID(), type, pickup, drop, quote, T);
        return pooled ? b.markPooled() : b;
    }

    private Booking withDriver(Booking b) {
        b.assignDriver(driver, T.plusSeconds(5));
        return b;
    }

    @Test
    void routesCloseTogetherCanShare() {
        Booking inCar = withDriver(ride(MG_ROAD, KORAMANGALA, ServiceType.CAR_MINI, true));
        Booking nearby = ride(Place.of(12.9760, 77.6055, "next door"), Place.of(12.9360, 77.6250, "next to the drop"), ServiceType.CAR_MINI, true);

        assertThat(pools.canJoin(nearby, List.of(inCar))).isTrue();
    }

    @Test
    void aFarAwayPickupOrDropCannotShare() {
        Booking inCar = withDriver(ride(MG_ROAD, KORAMANGALA, ServiceType.CAR_MINI, true));
        Booking farPickup = ride(Place.of(13.05, 77.60, "Hebbal"), KORAMANGALA, ServiceType.CAR_MINI, true);
        Booking farDrop = ride(MG_ROAD, Place.of(13.10, 77.60, "Yelahanka"), ServiceType.CAR_MINI, true);

        assertThat(pools.canJoin(farPickup, List.of(inCar))).isFalse();
        assertThat(pools.canJoin(farDrop, List.of(inCar))).isFalse();
    }

    @Test
    void aDifferentVehicleTypeCannotShare() {
        Booking inCar = withDriver(ride(MG_ROAD, KORAMANGALA, ServiceType.CAR_MINI, true));

        assertThat(pools.canJoin(ride(MG_ROAD, KORAMANGALA, ServiceType.CAR_SEDAN, true), List.of(inCar))).isFalse();
    }

    @Test
    void aFullCarTakesNobodyElse() {
        List<Booking> full = List.of(withDriver(ride(MG_ROAD, KORAMANGALA, ServiceType.CAR_MINI, true)),
                withDriver(ride(MG_ROAD, KORAMANGALA, ServiceType.CAR_MINI, true)),
                withDriver(ride(MG_ROAD, KORAMANGALA, ServiceType.CAR_MINI, true)));

        assertThat(pools.canJoin(ride(MG_ROAD, KORAMANGALA, ServiceType.CAR_MINI, true), full)).isFalse();
        assertThat(pools.canJoin(ride(MG_ROAD, KORAMANGALA, ServiceType.CAR_MINI, true), full.subList(0, 2))).isTrue();
    }

    @Test
    void onceARiderIsOnBoardTheCarIsClosed() {
        Booking inCar = withDriver(ride(MG_ROAD, KORAMANGALA, ServiceType.CAR_MINI, true));
        inCar.driverArrived(driver, T.plusSeconds(60));
        assertThat(pools.canJoin(ride(MG_ROAD, KORAMANGALA, ServiceType.CAR_MINI, true), List.of(inCar))).isTrue(); // arrived: still open

        inCar.start(driver, T.plusSeconds(120));

        assertThat(pools.canJoin(ride(MG_ROAD, KORAMANGALA, ServiceType.CAR_MINI, true), List.of(inCar))).isFalse();
    }

    @Test
    void aRiderWhoDidNotAskToShareNeverMakesTheCarShared() {
        Booking soloRider = withDriver(ride(MG_ROAD, KORAMANGALA, ServiceType.CAR_MINI, false));

        assertThat(pools.canJoin(ride(MG_ROAD, KORAMANGALA, ServiceType.CAR_MINI, true), List.of(soloRider))).isFalse();
    }

    @Test
    void theDriverGivingUpOneRideClearsItsGroup() {
        Booking b = withDriver(ride(MG_ROAD, KORAMANGALA, ServiceType.CAR_MINI, true));
        b.joinPool(UUID.randomUUID());

        b.cancelByDriver(driver, T.plusSeconds(30));

        assertThat(b.getPoolGroupId()).isNull();
        assertThat(b.isPoolRequested()).isTrue(); // still wants a shared ride; it goes back to matching
    }

    @Test
    void distanceIsInKilometres() {
        assertThat(PoolRules.km(MG_ROAD, KORAMANGALA)).isBetween(4.5, 6.0);
        assertThat(PoolRules.km(MG_ROAD, MG_ROAD)).isZero();
    }
}
