package com.ridebooking.booking.api;

import com.ridebooking.booking.application.payments.stripe.StripeProperties;
import com.ridebooking.booking.application.payments.stripe.StripeWebhookService;
import com.ridebooking.booking.application.payments.stripe.StripeWebhookVerifier;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.core.JacksonException;

/**
 * Where Stripe reports payment and refund results. It has no login (Stripe has no token), so the ONLY thing that
 * lets a request in is a valid signature over the exact body. Anything else gets 400 and nothing is read from it.
 *
 * <p>Answers: 200 when handled or deliberately ignored (Stripe stops retrying), 400 for a bad signature or body,
 * 503 if no signing secret is configured, 500 if processing failed (Stripe retries later, which is safe).
 */
@RestController
@ConditionalOnProperty(name = "ridebooking.payments.provider", havingValue = "stripe")
public class StripeWebhookController {

    private static final Logger log = LoggerFactory.getLogger(StripeWebhookController.class);

    private final StripeWebhookService service;
    private final StripeWebhookVerifier verifier; // null when no signing secret is configured
    private final Clock clock;

    public StripeWebhookController(StripeWebhookService service, StripeProperties props, Clock clock) {
        this.service = service;
        this.verifier = props.webhookSecret() == null || props.webhookSecret().isBlank()
                ? null : new StripeWebhookVerifier(props.webhookSecret());
        this.clock = clock;
        if (verifier == null) {
            log.warn("ridebooking.payments.stripe.webhook-secret (env STRIPE_WEBHOOK_SECRET) is not set; "
                    + "Stripe webhooks will be refused until it is");
        }
    }

    @PostMapping("/webhooks/stripe")
    public ResponseEntity<Void> receive(@RequestHeader(value = "Stripe-Signature", required = false) String signature,
                                        @RequestBody byte[] payload) {
        if (verifier == null) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
        }
        if (!verifier.verify(payload, signature, clock.instant())) {
            log.warn("Rejected a Stripe webhook with a missing or invalid signature");
            return ResponseEntity.badRequest().build();
        }
        try {
            service.handle(new String(payload, StandardCharsets.UTF_8));
            return ResponseEntity.ok().build();
        } catch (JacksonException notJson) {
            return ResponseEntity.badRequest().build();
        }
    }
}
