package com.ridebooking.booking.application;

import java.math.BigDecimal;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * What a rider pays for cancelling once a driver is committed. The amounts are a business decision: both default to
 * 0, which means cancelling stays free until the business sets real numbers.
 */
@ConfigurationProperties("ridebooking.cancellation")
public record CancellationProperties(
        /* cancelling this soon after a driver was matched is always free */
        @DefaultValue("2m") Duration gracePeriod,
        /* fee for cancelling after the grace period while the driver is on the way */
        @DefaultValue("0") BigDecimal feeMatched,
        /* fee for cancelling after the driver has reached the pickup */
        @DefaultValue("0") BigDecimal feeArrived,
        /* the driver must wait this long after arriving before closing the ride as a rider no-show */
        @DefaultValue("5m") Duration noShowWait,
        /* fee charged to the rider for a no-show. 0 (the default) means no fee */
        @DefaultValue("0") BigDecimal feeNoShow) {
}
