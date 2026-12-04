package com.ridebooking.booking.application.matching;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** How drivers are ordered before a ride is offered. Business-tunable: none of these numbers is a fixed policy. */
@ConfigurationProperties("ridebooking.matching.ranking")
public record RankingProperties(
        /* false: plain nearest-first, as before */
        @DefaultValue("true") boolean enabled,
        /* how many extra km of pickup distance one star is worth: with 1.0, a 5-star driver 1 km further beats a 4-star one */
        @DefaultValue("1.0") double kmPerStar,
        /* a driver with few ratings is pulled toward this average, so a first 5 (or 1) star rating cannot swing the order */
        @DefaultValue("4.5") double priorMean,
        /* the prior counts as this many ratings. A new driver is treated as having priorMean until real ratings outweigh it */
        @DefaultValue("5") double priorWeight,
        /* drivers whose plain average is below this are not offered rides at all. 0 switches the rule off */
        @DefaultValue("0") double minAverage,
        /* the minimum rule applies only once a driver has at least this many ratings (new drivers are never excluded) */
        @DefaultValue("5") int minCount,
        /* only cancellations this recent count against a driver */
        @DefaultValue("7d") java.time.Duration cancellationWindow,
        /* each recent cancellation adds this many km to the driver's score, as if they were further away */
        @DefaultValue("1.0") double kmPerCancellation,
        /* the cancellation penalty never goes above this, so one bad week is not a life sentence */
        @DefaultValue("5.0") double maxCancellationPenaltyKm,
        /* drivers with at least this many recent cancellations get no offers at all. 0 switches the rule off */
        @DefaultValue("0") int maxCancellations) {
}
