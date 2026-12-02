package com.ridebooking.booking.application.payments;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** How stuck payments and refunds are re-checked with the provider. */
@ConfigurationProperties("ridebooking.payments.reconcile")
public record ReconciliationProperties(
        /* false: nothing is retried automatically (the rider can still retry a payment, an admin can repeat a refund) */
        @DefaultValue("true") boolean enabled,
        /* how often the job looks for stuck items */
        @DefaultValue("1m") Duration interval,
        /* an item is only touched once it has been unchanged this long, so a request still in flight is left alone */
        @DefaultValue("2m") Duration minAge,
        /* at most this many payments and this many refunds per pass */
        @DefaultValue("50") int batchSize,
        /* a payment that has been tried this many times is left for a person to look at (it is logged as an error) */
        @DefaultValue("10") int maxPaymentAttempts,
        /* items older than this are NOT retried automatically: providers forget idempotency keys (Stripe: about 24h), so a late
           retry could charge or refund a second time. They are logged as errors for a person to check with the provider */
        @DefaultValue("20h") Duration maxAge) {
}
