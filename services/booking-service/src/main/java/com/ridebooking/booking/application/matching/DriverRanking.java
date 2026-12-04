package com.ridebooking.booking.application.matching;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Orders nearby drivers for an offer: a driver's score is their pickup distance plus a penalty for each star below
 * five, so a much better-rated driver can win over a slightly nearer one. Lower score goes first.
 *
 * <p>Fairness to new drivers: the rating used is smoothed toward a typical average, weighted like a few ratings
 * (a driver with no ratings counts as the prior average, never as zero). Drivers are excluded for a low rating only
 * after enough ratings exist to be meaningful. Pure rules, no I/O.
 */
public final class DriverRanking {

    private DriverRanking() {}

    /** A driver's running totals as stored in rating_stats. */
    public record DriverRating(int count, int sum) {
        public double average() {
            return count == 0 ? 0 : (double) sum / count;
        }
    }

    public static List<NearbyDriver> rank(List<NearbyDriver> nearby, Map<UUID, DriverRating> ratings, RankingProperties p) {
        return rank(nearby, ratings, Map.of(), p);
    }

    /** @param cancellations recent cancellations per driver (absent = none): each pushes a driver further down */
    public static List<NearbyDriver> rank(List<NearbyDriver> nearby, Map<UUID, DriverRating> ratings,
                                          Map<UUID, Integer> cancellations, RankingProperties p) {
        if (!p.enabled() || nearby.size() < 2 && p.minAverage() <= 0 && p.maxCancellations() <= 0) {
            return nearby;
        }
        return nearby.stream()
                .filter(d -> !tooLowlyRated(ratings.get(d.driverId()), p))
                .filter(d -> !tooManyCancellations(cancellations.getOrDefault(d.driverId(), 0), p))
                .sorted(Comparator.comparingDouble(d ->
                        score(d, ratings.get(d.driverId()), p) + cancellationPenalty(cancellations.getOrDefault(d.driverId(), 0), p)))
                .toList(); // stable: ties keep nearest-first
    }

    /** Extra km a driver's recent cancellations add to their score, capped. */
    static double cancellationPenalty(int recentCancellations, RankingProperties p) {
        return Math.min(Math.max(0, recentCancellations) * p.kmPerCancellation(), p.maxCancellationPenaltyKm());
    }

    static boolean tooManyCancellations(int recentCancellations, RankingProperties p) {
        return p.maxCancellations() > 0 && recentCancellations >= p.maxCancellations();
    }

    /** Smoothed rating: (sum + priorWeight * priorMean) / (count + priorWeight). No ratings gives exactly the prior mean. */
    static double effectiveRating(DriverRating r, RankingProperties p) {
        int count = r == null ? 0 : r.count();
        int sum = r == null ? 0 : r.sum();
        return (sum + p.priorWeight() * p.priorMean()) / (count + p.priorWeight());
    }

    static double score(NearbyDriver d, DriverRating r, RankingProperties p) {
        return d.distanceKm() + p.kmPerStar() * (5.0 - effectiveRating(r, p));
    }

    static boolean tooLowlyRated(DriverRating r, RankingProperties p) {
        return p.minAverage() > 0 && r != null && r.count() >= p.minCount() && r.average() < p.minAverage();
    }
}
