package com.ridebooking.booking.application;

import java.math.BigDecimal;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** Rules for shared rides. The discount and the distances are business decisions, so they are configuration. */
@ConfigurationProperties("ridebooking.pool")
public record PoolProperties(
        /* a shared ride costs the normal fare times this */
        @DefaultValue("0.70") BigDecimal fareMultiplier,
        /* most riders in one car at a time */
        @DefaultValue("3") int maxRiders,
        /* a new rider's pickup must be within this of every rider already in the car */
        @DefaultValue("1.0") double pickupRadiusKm,
        /* ...and their drop within this of every rider's drop */
        @DefaultValue("1.5") double dropRadiusKm) {}
