package com.ridebooking.booking.application.surge;

import java.math.BigDecimal;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Surge pricing: when open requests outnumber available drivers near a pickup, the fare is multiplied. The tiers
 * (how many requests per driver, and how much the fare goes up) are a business decision. It is OFF by default so
 * that no price changes until the business has chosen the numbers.
 */
@ConfigurationProperties("ridebooking.surge")
public record SurgeProperties(
        @DefaultValue("false") boolean enabled,
        /* open requests within this distance of the pickup count as demand */
        @DefaultValue("3") double demandRadiusKm,
        /* drivers within this distance of the pickup count as supply */
        @DefaultValue("5") double supplyRadiusKm,
        /* only requests made within this long count as demand */
        @DefaultValue("10m") Duration demandWindow,
        /* the driver count for an area is reused for this long, so a price check does not call driver-service every time */
        @DefaultValue("30s") Duration supplyCacheTtl,
        /* requests per driver at or above which each multiplier applies */
        @DefaultValue("1.5") double tier1Ratio,
        @DefaultValue("1.20") BigDecimal tier1Multiplier,
        @DefaultValue("2.5") double tier2Ratio,
        @DefaultValue("1.50") BigDecimal tier2Multiplier,
        @DefaultValue("4") double tier3Ratio,
        @DefaultValue("2.00") BigDecimal tier3Multiplier,
        /* safeguards: the fare is never multiplied by more than this, whatever the tiers say */
        @DefaultValue("2.00") BigDecimal maxMultiplier,
        /* and no surge at all unless at least this many requests are waiting, so one or two requests never move the price */
        @DefaultValue("3") int minOpenRequests) {}
