package com.ridebooking.booking.application.matching;

import static org.assertj.core.api.Assertions.assertThat;

import com.ridebooking.booking.application.matching.DriverRanking.DriverRating;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Better-rated drivers move up, new drivers are not punished, very low-rated ones can be dropped. */
class DriverRankingTest {

    final UUID near = UUID.randomUUID();
    final UUID mid = UUID.randomUUID();
    final UUID far = UUID.randomUUID();

    final RankingProperties defaults = new RankingProperties(true, 1.0, 4.5, 5, 0, 5, java.time.Duration.ofDays(7), 1.0, 5.0, 0);

    private NearbyDriver at(UUID id, double km) {
        return new NearbyDriver(id, 12.97, 77.60, km);
    }

    private List<UUID> order(List<NearbyDriver> drivers, Map<UUID, DriverRating> ratings, RankingProperties p) {
        return DriverRanking.rank(drivers, ratings, p).stream().map(NearbyDriver::driverId).toList();
    }

    @Test
    void withoutRatingsTheOrderIsStillNearestFirst() {
        var drivers = List.of(at(near, 1), at(mid, 2), at(far, 3));

        assertThat(order(drivers, Map.of(), defaults)).containsExactly(near, mid, far);
    }

    @Test
    void aMuchBetterRatedDriverBeatsASlightlyNearerOne() {
        var drivers = List.of(at(near, 1.0), at(far, 1.5));
        // near: 100 ratings averaging 3.0; far: 100 ratings averaging 5.0
        var ratings = Map.of(near, new DriverRating(100, 300), far, new DriverRating(100, 500));

        assertThat(order(drivers, ratings, defaults)).containsExactly(far, near);
    }

    @Test
    void aMuchNearerDriverStillWinsOverASlightlyBetterRatedOne() {
        var drivers = List.of(at(near, 0.5), at(far, 6.0));
        var ratings = Map.of(near, new DriverRating(100, 400), far, new DriverRating(100, 500));

        assertThat(order(drivers, ratings, defaults)).containsExactly(near, far);
    }

    @Test
    void aNewDriverCountsAsTheTypicalAverageNotAsZero() {
        assertThat(DriverRanking.effectiveRating(null, defaults)).isEqualTo(4.5);
        assertThat(DriverRanking.effectiveRating(new DriverRating(0, 0), defaults)).isEqualTo(4.5);
    }

    @Test
    void oneFirstRatingCannotSwingTheOrderMuch() {
        // a single 5-star: (5 + 5*4.5) / 6 = 4.58, not 5
        assertThat(DriverRanking.effectiveRating(new DriverRating(1, 5), defaults)).isBetween(4.5, 4.6);
        // a single 1-star: (1 + 22.5) / 6 = 3.92, not 1
        assertThat(DriverRanking.effectiveRating(new DriverRating(1, 1), defaults)).isBetween(3.9, 4.0);
    }

    @Test
    void ratingsOutweighThePriorAsTheyAccumulate() {
        assertThat(DriverRanking.effectiveRating(new DriverRating(1000, 3000), defaults)).isBetween(3.0, 3.02);
    }

    @Test
    void equalScoresKeepTheNearestFirstOrder() {
        var drivers = List.of(at(near, 1), at(mid, 1), at(far, 1));

        assertThat(order(drivers, Map.of(), defaults)).containsExactly(near, mid, far);
    }

    @Test
    void theMinimumRuleDropsLowRatedDriversOnlyAfterEnoughRatings() {
        var strict = new RankingProperties(true, 1.0, 4.5, 5, 3.5, 5, java.time.Duration.ofDays(7), 1.0, 5.0, 0);
        var drivers = List.of(at(near, 1), at(mid, 2), at(far, 3));
        var ratings = Map.of(
                near, new DriverRating(50, 100),  // average 2.0 with 50 ratings: dropped
                mid, new DriverRating(2, 2));     // average 1.0 but only 2 ratings: kept (too few to judge)

        assertThat(order(drivers, ratings, strict)).containsExactlyInAnyOrder(mid, far);
    }

    @Test
    void theMinimumRuleIsOffByDefault() {
        var drivers = List.of(at(near, 1));
        var ratings = Map.of(near, new DriverRating(500, 500));

        assertThat(order(drivers, ratings, defaults)).containsExactly(near);
    }

    @Test
    void switchedOffMeansExactlyTheGivenOrder() {
        var off = new RankingProperties(false, 1.0, 4.5, 5, 4.9, 1, java.time.Duration.ofDays(7), 1.0, 5.0, 0);
        var drivers = List.of(at(near, 1), at(far, 2));
        var ratings = Map.of(near, new DriverRating(100, 100));

        assertThat(order(drivers, ratings, off)).containsExactly(near, far);
    }

    // ---- drivers who keep cancelling -----------------------------------------------------------------

    @Test
    void aDriverWhoRecentlyCancelledFallsBehindASlightlyFartherOne() {
        var drivers = List.of(at(near, 0.1), at(mid, 0.6));

        assertThat(DriverRanking.rank(drivers, Map.of(), Map.of(near, 1), defaults).stream().map(NearbyDriver::driverId).toList())
                .containsExactly(mid, near); // 0.1 + 1.0 km penalty is worse than 0.6
    }

    @Test
    void theCancellationPenaltyIsCappedSoItIsNotPermanent() {
        assertThat(DriverRanking.cancellationPenalty(2, defaults)).isEqualTo(2.0);
        assertThat(DriverRanking.cancellationPenalty(50, defaults)).isEqualTo(5.0);
        assertThat(DriverRanking.cancellationPenalty(0, defaults)).isEqualTo(0.0);
    }

    @Test
    void noRecentCancellationsMeansNoChange() {
        var drivers = List.of(at(near, 1), at(mid, 2));

        assertThat(DriverRanking.rank(drivers, Map.of(), Map.of(), defaults).stream().map(NearbyDriver::driverId).toList())
                .containsExactly(near, mid);
    }

    @Test
    void theCancellationLimitDropsRepeatOffendersOnlyWhenSwitchedOn() {
        var strict = new RankingProperties(true, 1.0, 4.5, 5, 0, 5, java.time.Duration.ofDays(7), 1.0, 5.0, 3);
        var drivers = List.of(at(near, 1), at(mid, 2));
        var cancelled = Map.of(near, 3, mid, 2);

        assertThat(DriverRanking.rank(drivers, Map.of(), cancelled, strict).stream().map(NearbyDriver::driverId).toList()).containsExactly(mid);
        assertThat(DriverRanking.rank(drivers, Map.of(), cancelled, defaults)).hasSize(2); // off by default
    }
}
