package com.ridebooking.booking.application.surge;

import static org.assertj.core.api.Assertions.assertThat;

import com.ridebooking.booking.application.FareCalculator;
import com.ridebooking.booking.domain.ServiceType;
import java.math.BigDecimal;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class SurgePolicyTest {

    static SurgeProperties props() {
        return new SurgeProperties(true, 3, 5, Duration.ofMinutes(10), Duration.ofSeconds(30),
                1.5, new BigDecimal("1.20"), 2.5, new BigDecimal("1.50"), 4, new BigDecimal("2.00"),
                new BigDecimal("2.00"), 3);
    }

    @Test
    void noSurgeWhenDriversCoverTheDemand() {
        assertThat(SurgePolicy.multiplier(0, 5, props())).isEqualByComparingTo("1.00");
        assertThat(SurgePolicy.multiplier(7, 5, props())).isEqualByComparingTo("1.00"); // 1.4 requests per driver: below tier 1
    }

    @Test
    void multiplierStepsUpAtEachTierBoundary() {
        assertThat(SurgePolicy.multiplier(3, 2, props())).isEqualByComparingTo("1.20");  // 1.5 per driver: exactly tier 1
        assertThat(SurgePolicy.multiplier(5, 2, props())).isEqualByComparingTo("1.50");  // 2.5: tier 2
        assertThat(SurgePolicy.multiplier(8, 2, props())).isEqualByComparingTo("2.00");  // 4.0: tier 3
        assertThat(SurgePolicy.multiplier(100, 2, props())).isEqualByComparingTo("2.00"); // never above the top tier
    }

    @Test
    void noDriversAtAllIsHandledWithoutDividingByZero() {
        assertThat(SurgePolicy.multiplier(0, 0, props())).isEqualByComparingTo("1.00");
        assertThat(SurgePolicy.multiplier(4, 0, props())).isEqualByComparingTo("2.00"); // 4 requests, treated as 1 driver
    }

    @Test
    void aMisconfiguredTierCanNeverDiscountAFare() {
        SurgeProperties bad = new SurgeProperties(true, 3, 5, Duration.ofMinutes(10), Duration.ofSeconds(30),
                1.0, new BigDecimal("0.50"), 2.5, new BigDecimal("1.50"), 4, new BigDecimal("2.00"),
                new BigDecimal("2.00"), 3);

        assertThat(SurgePolicy.multiplier(2, 1, bad)).isEqualByComparingTo("1.00");
    }

    @Test
    void aMeteredFareKeepsTheSurgeButStaysUnderTheCap() {
        FareCalculator fares = new FareCalculator();
        BigDecimal estimate = new BigDecimal("200.00");

        var normal = fares.metered(ServiceType.CAR_MINI, estimate, 5000, 900);
        var surged = fares.metered(ServiceType.CAR_MINI, estimate, 5000, 900, new BigDecimal("1.50"));
        var wild = fares.metered(ServiceType.CAR_MINI, estimate, 50_000, 9000, new BigDecimal("2.00"));

        assertThat(surged.fare()).isEqualByComparingTo(normal.fare().multiply(new BigDecimal("1.50")).setScale(2, java.math.RoundingMode.HALF_UP));
        assertThat(wild.fare()).isEqualByComparingTo("300.00"); // 1.5 x the estimate, whatever the meter says
        assertThat(wild.capped()).isTrue();
    }

    @Test
    void theFareIsNeverMultipliedByMoreThanTheCap() {
        SurgeProperties capped = new SurgeProperties(true, 3, 5, Duration.ofMinutes(10), Duration.ofSeconds(30),
                1.5, new BigDecimal("1.20"), 2.5, new BigDecimal("1.50"), 4, new BigDecimal("2.00"),
                new BigDecimal("1.40"), 3);

        assertThat(SurgePolicy.multiplier(3, 2, capped)).isEqualByComparingTo("1.20"); // under the cap: unchanged
        assertThat(SurgePolicy.multiplier(5, 2, capped)).isEqualByComparingTo("1.40"); // tier says 1.50, cap says 1.40
        assertThat(SurgePolicy.multiplier(100, 1, capped)).isEqualByComparingTo("1.40");
    }

    @Test
    void aCapBelowOneCannotDiscountEither() {
        SurgeProperties silly = new SurgeProperties(true, 3, 5, Duration.ofMinutes(10), Duration.ofSeconds(30),
                1.5, new BigDecimal("1.20"), 2.5, new BigDecimal("1.50"), 4, new BigDecimal("2.00"),
                new BigDecimal("0.50"), 3);

        assertThat(SurgePolicy.multiplier(10, 1, silly)).isEqualByComparingTo("1.00");
    }

    @Test
    void aHandfulOfRequestsIsNotASurgeEvenWithNoDrivers() {
        assertThat(SurgePolicy.multiplier(2, 0, props())).isEqualByComparingTo("1.00"); // below the 3-request minimum
        assertThat(SurgePolicy.multiplier(3, 0, props())).isEqualByComparingTo("1.50"); // 3 requests, no drivers: tier 2
    }
}
