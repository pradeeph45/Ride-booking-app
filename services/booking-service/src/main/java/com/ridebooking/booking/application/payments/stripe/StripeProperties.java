package com.ridebooking.booking.application.payments.stripe;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Settings for the Stripe adapter (used only when {@code ridebooking.payments.provider=stripe}).
 * The secret key comes from the environment only and must never be committed or logged.
 */
@ConfigurationProperties("ridebooking.payments.stripe")
public record StripeProperties(
        /* the Stripe secret API key (sk_test_... or sk_live_...), from STRIPE_SECRET_KEY. Never put a value in a file */
        @DefaultValue("") String secretKey,
        @DefaultValue("https://api.stripe.com") String baseUrl,
        @DefaultValue("3s") Duration connectTimeout,
        /* a charge can legitimately take a few seconds; a timeout is treated as "outcome unknown", never as a decline */
        @DefaultValue("15s") Duration readTimeout,
        /* the webhook endpoint's signing secret (whsec_...), from STRIPE_WEBHOOK_SECRET. Without it webhooks are refused */
        @DefaultValue("") String webhookSecret) {
}
