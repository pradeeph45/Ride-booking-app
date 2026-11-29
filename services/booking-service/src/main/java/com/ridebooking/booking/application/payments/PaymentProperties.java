package com.ridebooking.booking.application.payments;

import java.math.BigDecimal;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("ridebooking.payments")
public record PaymentProperties(
        /* share of the (tax-inclusive) fare that is tax, e.g. 0.05. The real rate is a finance decision: 0 until set */
        @DefaultValue("0") BigDecimal taxRate,
        /* SIMULATED PROVIDER ONLY, for demos: charges above this amount are declined. Leave unset everywhere else */
        BigDecimal simulatedDeclineOver) {
}
