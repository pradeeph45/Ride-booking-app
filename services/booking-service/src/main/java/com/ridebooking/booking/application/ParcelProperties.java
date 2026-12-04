package com.ridebooking.booking.application;

import com.ridebooking.booking.domain.ParcelSize;
import java.math.BigDecimal;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** Parcel pricing and safety limits. The multipliers are a business decision, so they are configuration. */
@ConfigurationProperties("ridebooking.parcel")
public record ParcelProperties(
        /* a parcel costs the vehicle's normal fare times the multiplier for its size */
        @DefaultValue("1.00") BigDecimal smallMultiplier,
        @DefaultValue("1.25") BigDecimal mediumMultiplier,
        @DefaultValue("1.60") BigDecimal largeMultiplier,
        /* after this many wrong delivery codes the code locks */
        @DefaultValue("5") int maxCodeAttempts) {

    public BigDecimal multiplierFor(ParcelSize size) {
        return switch (size) {
            case SMALL -> smallMultiplier;
            case MEDIUM -> mediumMultiplier;
            case LARGE -> largeMultiplier;
        };
    }
}
