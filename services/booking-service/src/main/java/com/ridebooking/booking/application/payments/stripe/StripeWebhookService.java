package com.ridebooking.booking.application.payments.stripe;

import com.ridebooking.booking.application.payments.PaymentGateway;
import com.ridebooking.booking.application.payments.PaymentService;
import com.ridebooking.booking.application.payments.RefundService;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Turns a verified Stripe event into the same "outcome" our own charge and refund calls produce, and records it
 * through the same locked write. Whoever learns the result first (our request, a retry, or this webhook) wins, and the
 * others change nothing, so duplicates, replays and out-of-order events are all harmless. That is why no separate
 * event-id table is needed.
 *
 * <p>Items are found through the metadata WE put on them when we called Stripe (payment_id, refund_id), never by
 * trusting an amount or customer in the event. Events about anything else are ignored.
 */
@Service
@ConditionalOnProperty(name = "ridebooking.payments.provider", havingValue = "stripe")
public class StripeWebhookService {

    private static final Logger log = LoggerFactory.getLogger(StripeWebhookService.class);

    public enum Result { HANDLED, IGNORED }

    private final PaymentService payments;
    private final RefundService refunds;
    private final JsonMapper json = JsonMapper.builder().build();

    public StripeWebhookService(PaymentService payments, RefundService refunds) {
        this.payments = payments;
        this.refunds = refunds;
    }

    /** @throws tools.jackson.core.JacksonException when the body is not JSON (the caller answers 400) */
    public Result handle(String body) {
        JsonNode event = json.readTree(body);
        String type = event.path("type").asText("");
        JsonNode object = event.path("data").path("object");
        return switch (type) {
            case "payment_intent.succeeded" -> payment(object, new PaymentGateway.Approved(object.path("id").asText()));
            case "payment_intent.payment_failed" -> payment(object, new PaymentGateway.Declined(
                    reason(object.path("last_payment_error").path("message").asText(""), "The payment failed")));
            case "refund.updated", "refund.failed", "charge.refund.updated" -> refund(object);
            default -> Result.IGNORED;
        };
    }

    private Result payment(JsonNode object, PaymentGateway.Result outcome) {
        UUID paymentId = uuid(object.path("metadata").path("payment_id").asText(""));
        if (paymentId == null) {
            return Result.IGNORED; // not a payment we created
        }
        if (payments.applyProviderOutcome(paymentId, outcome) == null) {
            log.warn("Stripe reported on payment {} which we do not know; ignoring", paymentId);
            return Result.IGNORED;
        }
        return Result.HANDLED;
    }

    private Result refund(JsonNode object) {
        UUID refundId = uuid(object.path("metadata").path("refund_id").asText(""));
        if (refundId == null) {
            return Result.IGNORED;
        }
        String status = object.path("status").asText("");
        PaymentGateway.Result outcome = switch (status) {
            case "succeeded" -> new PaymentGateway.Approved(object.path("id").asText());
            case "failed", "canceled" -> new PaymentGateway.Declined(
                    reason(object.path("failure_reason").asText(""), "The refund was " + status));
            default -> null; // pending / requires_action: nothing final to record yet
        };
        if (outcome == null) {
            return Result.IGNORED;
        }
        if (refunds.applyOutcome(refundId, outcome) == null) {
            log.warn("Stripe reported on refund {} which we do not know; ignoring", refundId);
            return Result.IGNORED;
        }
        return Result.HANDLED;
    }

    private static UUID uuid(String s) {
        try {
            return s.isEmpty() ? null : UUID.fromString(s);
        } catch (IllegalArgumentException notOurs) {
            return null;
        }
    }

    private static String reason(String fromStripe, String fallback) {
        return fromStripe.isBlank() ? fallback : fromStripe;
    }
}
