package com.ridebooking.booking.application;

import java.math.BigDecimal;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** What the platform keeps from each trip, and the smallest payout a driver can ask for. Business decisions, so configuration. */
@ConfigurationProperties("ridebooking.earnings")
public record EarningsProperties(
        @DefaultValue("0.20") BigDecimal commissionRate,
        @DefaultValue("100.00") BigDecimal minPayout) {
}
