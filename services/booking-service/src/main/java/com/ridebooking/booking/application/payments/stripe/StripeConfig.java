package com.ridebooking.booking.application.payments.stripe;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Builds the Stripe client only when Stripe is the chosen provider, so a missing key fails startup with a clear message. */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "ridebooking.payments.provider", havingValue = "stripe")
class StripeConfig {

    @Bean
    StripeClient stripeClient(StripeProperties props) {
        return new StripeClient(props);
    }
}
