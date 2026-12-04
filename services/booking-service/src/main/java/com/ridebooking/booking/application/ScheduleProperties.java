package com.ridebooking.booking.application;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** Rules for booking a ride for later. */
@ConfigurationProperties("ridebooking.scheduling")
public record ScheduleProperties(
        /* a scheduled pickup must be at least this far in the future */
        @DefaultValue("15m") Duration minNotice,
        /* ...and no further than this */
        @DefaultValue("30d") Duration maxAhead,
        /* the search for a driver starts this long before the pickup time */
        @DefaultValue("10m") Duration leadTime) {}
