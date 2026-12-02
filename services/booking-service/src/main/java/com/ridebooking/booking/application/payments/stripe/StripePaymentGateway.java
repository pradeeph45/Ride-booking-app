package com.ridebooking.booking.application.payments.stripe;

import com.ridebooking.booking.application.payments.PaymentGateway;
import com.ridebooking.booking.domain.RiderPaymentMethod;
import com.ridebooking.booking.domain.RiderPaymentMethodRepository;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Charges and refunds through Stripe, using the card the rider saved earlier (no card data ever reaches this service).
 *
 * <p>How Stripe's answers map to ours (the rule that matters: only a definite "no" is a {@link Declined}; anything
 * uncertain throws, so the payment stays PENDING and the same idempotency key resolves it later):
 * <ul>
 *   <li>succeeded: {@link Approved}. A card problem (402) or a payment that needs the rider to act: {@link Declined}.</li>
 *   <li>processing, timeouts, 409, 429, 5xx: throws, i.e. outcome unknown.</li>
 *   <li>other 4xx (bad key, bad request): throws too. That is OUR configuration problem, not the rider's, so it must
 *       not be shown to them as a decline.</li>
 * </ul>
 *
 * <p>Stripe forgets idempotency keys after about 24 hours, so a retry after that could charge again. The
 * reconciliation job therefore stops retrying items older than {@code reconcile.max-age}.
 */
@Component
@ConditionalOnProperty(name = "ridebooking.payments.provider", havingValue = "stripe")
public class StripePaymentGateway implements PaymentGateway {

    /** Currencies with no minor unit: they would need different amount maths, so they are refused rather than guessed. */
    private static final Set<String> UNSUPPORTED = Set.of("JPY", "KRW", "VND", "CLP", "BIF", "DJF", "GNF", "KMF", "MGA", "PYG",
            "RWF", "UGX", "VUV", "XAF", "XOF", "XPF", "BHD", "JOD", "KWD", "OMR", "TND");

    private final StripeClient stripe;
    private final RiderPaymentMethodRepository methods;

    public StripePaymentGateway(StripeClient stripe, RiderPaymentMethodRepository methods) {
        this.stripe = stripe;
        this.methods = methods;
    }

    @Override
    public Result charge(ChargeRequest request) {
        RiderPaymentMethod method = methods.findById(request.riderId()).orElse(null);
        if (method == null || method.getProviderPaymentMethodId() == null) {
            return new Declined("No payment method on file");
        }
        Map<String, String> form = new LinkedHashMap<>();
        form.put("amount", minorUnits(request.amount(), request.currency()));
        form.put("currency", request.currency().toLowerCase(Locale.ROOT));
        form.put("customer", method.getProviderCustomerId());
        form.put("payment_method", method.getProviderPaymentMethodId());
        form.put("confirm", "true");
        form.put("off_session", "true");
        form.put("metadata[payment_id]", request.idempotencyKey());

        StripeClient.Response r = stripe.post("/v1/payment_intents", form, "pay-" + request.idempotencyKey());
        if (r.ok()) {
            String status = r.body().path("status").asText("");
            return switch (status) {
                case "succeeded" -> new Approved(r.body().path("id").asText());
                case "processing" -> throw new IllegalStateException("Stripe is still processing the payment");
                case "requires_action", "requires_confirmation" -> new Declined("The card needs extra verification");
                default -> new Declined("The card could not be charged");
            };
        }
        if (r.status() == 402 || "card_error".equals(r.errorType())) {
            return new Declined(declineReason(r));
        }
        throw new IllegalStateException("Stripe could not complete the charge (HTTP " + r.status() + ", " + r.errorCode() + ")");
    }

    @Override
    public Result refund(RefundRequest request) {
        Map<String, String> form = new LinkedHashMap<>();
        form.put("payment_intent", request.chargeReference());
        form.put("amount", minorUnits(request.amount(), request.currency()));
        form.put("metadata[refund_id]", request.idempotencyKey());

        StripeClient.Response r = stripe.post("/v1/refunds", form, "refund-" + request.idempotencyKey());
        if (r.ok()) {
            String status = r.body().path("status").asText("");
            return switch (status) {
                // "pending" still means Stripe accepted it; the money is on its way, so it is not a failure
                case "succeeded", "pending", "requires_action" -> new Approved(r.body().path("id").asText());
                default -> new Declined("The refund was " + (status.isBlank() ? "not completed" : status));
            };
        }
        if (r.status() == 402 || "card_error".equals(r.errorType()) || "charge_already_refunded".equals(r.errorCode())) {
            return new Declined(declineReason(r));
        }
        throw new IllegalStateException("Stripe could not complete the refund (HTTP " + r.status() + ", " + r.errorCode() + ")");
    }

    /** Whole minor units (paise, cents). Amounts here always have two decimals, so this is exact. */
    static String minorUnits(BigDecimal amount, String currency) {
        if (UNSUPPORTED.contains(currency.toUpperCase(Locale.ROOT))) {
            throw new IllegalArgumentException("Currency " + currency + " is not supported by the Stripe adapter");
        }
        return amount.movePointRight(2).setScale(0, java.math.RoundingMode.UNNECESSARY).toPlainString();
    }

    private static String declineReason(StripeClient.Response r) {
        String msg = r.errorMessage();
        return msg.isBlank() ? (r.errorCode().isBlank() ? "Declined by the card issuer" : r.errorCode()) : msg;
    }
}
