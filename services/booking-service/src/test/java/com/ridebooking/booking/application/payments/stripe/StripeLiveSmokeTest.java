package com.ridebooking.booking.application.payments.stripe;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.ridebooking.booking.application.payments.PaymentGateway;
import com.ridebooking.booking.application.payments.PaymentGateway.Approved;
import com.ridebooking.booking.application.payments.PaymentGateway.Declined;
import com.ridebooking.booking.domain.RiderPaymentMethod;
import com.ridebooking.booking.domain.RiderPaymentMethodRepository;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

/**
 * Talks to the REAL Stripe, in TEST mode only. It is skipped unless the environment variable STRIPE_SECRET_KEY holds a
 * key starting with {@code sk_test_}, so it never runs in CI or by accident, and a live key can never trigger it.
 *
 * <p>Run it yourself (the key stays in your shell and is never written to a file):
 * <pre>
 *   $env:STRIPE_SECRET_KEY = "sk_test_..."        (PowerShell)
 *   mvn -o test -Dtest=StripeLiveSmokeTest -pl services/booking-service
 * </pre>
 * It creates throwaway customers and charges in your Stripe TEST account (no real money). It uses USD so it works
 * on any account; INR off-session payments need extra account setup with Stripe, which is a separate check.
 * Stripe's test cards are used in place of the app's card form: pm_card_visa always works,
 * pm_card_chargeCustomerFail saves fine but is declined when charged.
 */
@EnabledIfEnvironmentVariable(named = "STRIPE_SECRET_KEY", matches = "sk_test_.+")
class StripeLiveSmokeTest {

    final StripeClient stripe = new StripeClient(new StripeProperties(System.getenv("STRIPE_SECRET_KEY"),
            "https://api.stripe.com", Duration.ofSeconds(5), Duration.ofSeconds(30), ""));
    final StripePaymentMethodProvider provider = new StripePaymentMethodProvider(stripe);
    final RiderPaymentMethodRepository methods = mock(RiderPaymentMethodRepository.class);
    final StripePaymentGateway gateway = new StripePaymentGateway(stripe, methods);

    /** The same two steps as the app: we start a setup; the "app" (here: Stripe's test card) completes it; we verify. */
    private String saveCard(UUID rider, String testPaymentMethod) {
        String customer = provider.createCustomer(rider);
        PaymentMethodSetup setup = new PaymentMethodSetup(customer, provider.beginSetup(customer).setupId());
        var confirm = stripe.post("/v1/setup_intents/" + setup.setupId() + "/confirm",
                Map.of("payment_method", testPaymentMethod), "smoke-confirm-" + UUID.randomUUID());
        assertThat(confirm.ok()).as("confirming the test setup: %s", confirm.errorMessage()).isTrue();

        String pm = provider.completeSetup(customer, setup.setupId()).orElseThrow();
        RiderPaymentMethod saved = RiderPaymentMethod.forCustomer(rider, customer, Instant.now());
        saved.attach(pm, Instant.now());
        when(methods.findById(rider)).thenReturn(Optional.of(saved));
        return customer;
    }

    private record PaymentMethodSetup(String customerId, String setupId) { }

    private PaymentGateway.ChargeRequest charge(UUID rider, String key, String amount) {
        return new PaymentGateway.ChargeRequest(key, rider, new BigDecimal(amount), "USD");
    }

    @Test
    void aSavedCardIsChargedThenPartiallyRefunded() {
        UUID rider = UUID.randomUUID();
        saveCard(rider, "pm_card_visa");

        var charged = gateway.charge(charge(rider, UUID.randomUUID().toString(), "12.50"));
        assertThat(charged).isInstanceOf(Approved.class);
        String paymentIntent = ((Approved) charged).reference();
        assertThat(paymentIntent).startsWith("pi_");

        var refunded = gateway.refund(new PaymentGateway.RefundRequest(UUID.randomUUID().toString(), paymentIntent, new BigDecimal("2.50"), "USD"));
        assertThat(refunded).isInstanceOf(Approved.class);
        assertThat(((Approved) refunded).reference()).startsWith("re_");
    }

    @Test
    void theSameChargeKeyTwiceIsOneCharge() {
        UUID rider = UUID.randomUUID();
        saveCard(rider, "pm_card_visa");
        String key = UUID.randomUUID().toString();

        var first = gateway.charge(charge(rider, key, "5.00"));
        var second = gateway.charge(charge(rider, key, "5.00"));

        assertThat(first).isInstanceOf(Approved.class);
        assertThat(second).isEqualTo(first); // same payment intent id: Stripe replayed the first answer, it did not charge again
    }

    @Test
    void aCardThatIsDeclinedWhenChargedIsADeclineNotAnError() {
        UUID rider = UUID.randomUUID();
        saveCard(rider, "pm_card_chargeCustomerFail");

        var result = gateway.charge(charge(rider, UUID.randomUUID().toString(), "5.00"));

        assertThat(result).isInstanceOf(Declined.class);
    }

    @Test
    void aRefundForTheSameKeyTwiceIsOneRefund() {
        UUID rider = UUID.randomUUID();
        saveCard(rider, "pm_card_visa");
        String paymentIntent = ((Approved) gateway.charge(charge(rider, UUID.randomUUID().toString(), "8.00"))).reference();
        String key = UUID.randomUUID().toString();

        var first = gateway.refund(new PaymentGateway.RefundRequest(key, paymentIntent, new BigDecimal("3.00"), "USD"));
        var second = gateway.refund(new PaymentGateway.RefundRequest(key, paymentIntent, new BigDecimal("3.00"), "USD"));

        assertThat(first).isInstanceOf(Approved.class);
        assertThat(second).isEqualTo(first);
    }

    @Test
    void someoneElsesSetupCannotBeClaimed() {
        UUID alice = UUID.randomUUID();
        UUID mallory = UUID.randomUUID();
        String aliceCustomer = provider.createCustomer(alice);
        String malloryCustomer = provider.createCustomer(mallory);
        String aliceSetup = provider.beginSetup(aliceCustomer).setupId();
        stripe.post("/v1/setup_intents/" + aliceSetup + "/confirm", Map.of("payment_method", "pm_card_visa"), "smoke-" + UUID.randomUUID());

        assertThat(provider.completeSetup(aliceCustomer, aliceSetup)).isPresent();
        assertThat(provider.completeSetup(malloryCustomer, aliceSetup)).isEmpty();
    }

    @Test
    void anUnfinishedSetupIsNotAccepted() {
        UUID rider = UUID.randomUUID();
        String customer = provider.createCustomer(rider);
        String setup = provider.beginSetup(customer).setupId(); // never confirmed

        assertThat(provider.completeSetup(customer, setup)).isEmpty();
    }
}
