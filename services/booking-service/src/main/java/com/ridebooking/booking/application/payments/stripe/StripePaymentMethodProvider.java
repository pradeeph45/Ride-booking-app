package com.ridebooking.booking.application.payments.stripe;

import com.ridebooking.booking.application.payments.PaymentMethodProvider;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** Saves cards with Stripe SetupIntents: the card is typed into the Stripe form in the app, never sent to us. */
@Component
@ConditionalOnProperty(name = "ridebooking.payments.provider", havingValue = "stripe")
public class StripePaymentMethodProvider implements PaymentMethodProvider {

    /** Stripe ids are letters, digits and underscores. Checked before one is placed in a URL path. */
    private static final Pattern ID = Pattern.compile("[A-Za-z0-9_]{1,100}");

    private final StripeClient stripe;

    public StripePaymentMethodProvider(StripeClient stripe) {
        this.stripe = stripe;
    }

    @Override
    public String createCustomer(UUID riderId) {
        Map<String, String> form = new LinkedHashMap<>();
        form.put("metadata[rider_id]", riderId.toString());
        // the key is derived from the rider, so two racing requests get the same customer instead of two
        StripeClient.Response r = stripe.post("/v1/customers", form, "customer-" + riderId);
        if (!r.ok() || r.body().path("id").asText("").isEmpty()) {
            throw new IllegalStateException("Stripe could not create the customer (HTTP " + r.status() + ")");
        }
        return r.body().path("id").asText();
    }

    @Override
    public SetupSession beginSetup(String customerId) {
        Map<String, String> form = new LinkedHashMap<>();
        form.put("customer", customerId);
        form.put("usage", "off_session");
        form.put("payment_method_types[]", "card");
        StripeClient.Response r = stripe.post("/v1/setup_intents", form, "setup-" + UUID.randomUUID());
        String id = r.body().path("id").asText("");
        String secret = r.body().path("client_secret").asText("");
        if (!r.ok() || id.isEmpty() || secret.isEmpty()) {
            throw new IllegalStateException("Stripe could not start the card setup (HTTP " + r.status() + ")");
        }
        return new SetupSession(id, secret);
    }

    @Override
    public Optional<String> completeSetup(String customerId, String setupId) {
        if (!ID.matcher(setupId).matches()) {
            return Optional.empty();
        }
        StripeClient.Response r = stripe.get("/v1/setup_intents/" + setupId);
        if (!r.ok()) {
            return Optional.empty();
        }
        boolean ours = customerId.equals(r.body().path("customer").asText(""));
        boolean done = "succeeded".equals(r.body().path("status").asText(""));
        String pm = r.body().path("payment_method").asText("");
        return ours && done && !pm.isEmpty() ? Optional.of(pm) : Optional.empty();
    }
}
