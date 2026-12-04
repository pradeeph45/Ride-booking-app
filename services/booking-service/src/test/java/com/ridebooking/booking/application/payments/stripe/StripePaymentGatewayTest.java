package com.ridebooking.booking.application.payments.stripe;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.ridebooking.booking.application.payments.PaymentGateway;
import com.ridebooking.booking.application.payments.PaymentGateway.Approved;
import com.ridebooking.booking.application.payments.PaymentGateway.Declined;
import com.ridebooking.booking.domain.RiderPaymentMethod;
import com.ridebooking.booking.domain.RiderPaymentMethodRepository;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The Stripe adapter against a local stand-in server: what it sends, and how every kind of answer is interpreted. */
class StripePaymentGatewayTest {

    record Seen(String method, String path, String authorization, String idempotencyKey, String body) { }

    HttpServer server;
    final AtomicReference<Seen> seen = new AtomicReference<>();
    volatile int replyStatus = 200;
    volatile String replyBody = "{}";

    final RiderPaymentMethodRepository methods = mock(RiderPaymentMethodRepository.class);
    final UUID rider = UUID.randomUUID();
    StripePaymentGateway gateway;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            seen.set(new Seen(exchange.getRequestMethod(), exchange.getRequestURI().getPath(),
                    exchange.getRequestHeaders().getFirst("Authorization"), exchange.getRequestHeaders().getFirst("Idempotency-Key"), body));
            byte[] out = replyBody.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(replyStatus, out.length);
            exchange.getResponseBody().write(out);
            exchange.close();
        });
        server.start();
        var props = new StripeProperties("sk_test_dummy_key", "http://127.0.0.1:" + server.getAddress().getPort(),
                Duration.ofSeconds(2), Duration.ofSeconds(3), "");
        gateway = new StripePaymentGateway(new StripeClient(props), methods);
        RiderPaymentMethod saved = RiderPaymentMethod.forCustomer(rider, "cus_123", Instant.now());
        saved.attach("pm_456", Instant.now());
        when(methods.findById(rider)).thenReturn(Optional.of(saved));
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private PaymentGateway.ChargeRequest charge(String amount) {
        return new PaymentGateway.ChargeRequest("11111111-2222-3333-4444-555555555555", rider, new BigDecimal(amount), "INR");
    }

    private PaymentGateway.RefundRequest refund(String amount) {
        return new PaymentGateway.RefundRequest("99999999-2222-3333-4444-555555555555", "pi_abc", new BigDecimal(amount), "INR");
    }

    // ---- charging -------------------------------------------------------------------------------------------

    @Test
    void aChargeSendsTheRightRequestAndIsApprovedWhenStripeSucceeds() {
        replyBody = "{\"id\":\"pi_abc\",\"status\":\"succeeded\"}";

        var result = gateway.charge(charge("148.50"));

        assertThat(result).isEqualTo(new Approved("pi_abc"));
        Seen s = seen.get();
        assertThat(s.method()).isEqualTo("POST");
        assertThat(s.path()).isEqualTo("/v1/payment_intents");
        assertThat(s.authorization()).isEqualTo("Bearer sk_test_dummy_key");
        assertThat(s.idempotencyKey()).isEqualTo("pay-11111111-2222-3333-4444-555555555555");
        assertThat(s.body()).contains("amount=14850", "currency=inr", "customer=cus_123", "payment_method=pm_456",
                "confirm=true", "off_session=true");
    }

    @Test
    void aRiderWithNoSavedCardIsDeclinedWithoutCallingStripe() {
        when(methods.findById(rider)).thenReturn(Optional.empty());

        assertThat(gateway.charge(charge("10.00"))).isEqualTo(new Declined("No payment method on file"));
        assertThat(seen.get()).isNull();
    }

    @Test
    void aCardDeclineIsADeclineWithStripesReason() {
        replyStatus = 402;
        replyBody = "{\"error\":{\"type\":\"card_error\",\"code\":\"card_declined\",\"message\":\"Your card was declined.\"}}";

        assertThat(gateway.charge(charge("10.00"))).isEqualTo(new Declined("Your card was declined."));
    }

    @Test
    void aPaymentThatNeedsTheRiderToActIsADecline() {
        replyBody = "{\"id\":\"pi_abc\",\"status\":\"requires_action\"}";

        assertThat(gateway.charge(charge("10.00"))).isInstanceOf(Declined.class);
    }

    @Test
    void aPaymentStillProcessingIsUnknownNotDeclined() {
        replyBody = "{\"id\":\"pi_abc\",\"status\":\"processing\"}";

        assertThatThrownBy(() -> gateway.charge(charge("10.00"))).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void serverErrorsRateLimitsAndConflictsAreUnknownNotDeclined() {
        for (int status : new int[] {500, 503, 429, 409}) {
            replyStatus = status;
            replyBody = "{\"error\":{\"type\":\"api_error\",\"message\":\"try later\"}}";
            assertThatThrownBy(() -> gateway.charge(charge("10.00"))).isInstanceOf(IllegalStateException.class);
        }
    }

    @Test
    void aBadApiKeyIsOurProblemNotTheRidersDecline() {
        replyStatus = 401;
        replyBody = "{\"error\":{\"type\":\"invalid_request_error\",\"message\":\"Invalid API Key provided: sk_test_***\"}}";

        assertThatThrownBy(() -> gateway.charge(charge("10.00"))).isInstanceOf(IllegalStateException.class)
                .hasMessageNotContaining("sk_test_dummy_key");
    }

    @Test
    void anUnreachableStripeIsUnknown() {
        server.stop(0);

        assertThatThrownBy(() -> gateway.charge(charge("10.00"))).isInstanceOf(RuntimeException.class);
    }

    @Test
    void currenciesWithoutMinorUnitsAreRefusedRatherThanMischarged() {
        var yen = new PaymentGateway.ChargeRequest("k", rider, new BigDecimal("100.00"), "JPY");

        assertThatThrownBy(() -> gateway.charge(yen)).isInstanceOf(IllegalArgumentException.class);
        assertThat(seen.get()).isNull();
    }

    // ---- refunding ------------------------------------------------------------------------------------------

    @Test
    void aRefundSendsTheRightRequestAndIsApproved() {
        replyBody = "{\"id\":\"re_789\",\"status\":\"succeeded\"}";

        assertThat(gateway.refund(refund("20.00"))).isEqualTo(new Approved("re_789"));

        Seen s = seen.get();
        assertThat(s.path()).isEqualTo("/v1/refunds");
        assertThat(s.idempotencyKey()).isEqualTo("refund-99999999-2222-3333-4444-555555555555");
        assertThat(s.body()).contains("payment_intent=pi_abc", "amount=2000");
    }

    @Test
    void aPendingRefundIsStillAccepted() {
        replyBody = "{\"id\":\"re_789\",\"status\":\"pending\"}";

        assertThat(gateway.refund(refund("20.00"))).isEqualTo(new Approved("re_789"));
    }

    @Test
    void aFailedRefundIsDeclined() {
        replyBody = "{\"id\":\"re_789\",\"status\":\"failed\"}";

        assertThat(gateway.refund(refund("20.00"))).isInstanceOf(Declined.class);
    }

    @Test
    void anAlreadyRefundedChargeIsDeclinedNotRetriedForever() {
        replyStatus = 400;
        replyBody = "{\"error\":{\"type\":\"invalid_request_error\",\"code\":\"charge_already_refunded\",\"message\":\"Charge has already been refunded.\"}}";

        assertThat(gateway.refund(refund("20.00"))).isEqualTo(new Declined("Charge has already been refunded."));
    }

    @Test
    void aRefundServerErrorIsUnknown() {
        replyStatus = 500;
        replyBody = "{}";

        assertThatThrownBy(() -> gateway.refund(refund("20.00"))).isInstanceOf(IllegalStateException.class);
    }

    // ---- startup ----------------------------------------------------------------------------------------------

    @Test
    void startupFailsClearlyWhenTheKeyIsMissing() {
        var noKey = new StripeProperties("", "https://api.stripe.com", Duration.ofSeconds(1), Duration.ofSeconds(1), "");

        assertThatThrownBy(() -> new StripeClient(noKey)).isInstanceOf(IllegalStateException.class).hasMessageContaining("STRIPE_SECRET_KEY");
    }
}
