package com.ridebooking.booking.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ridebooking.booking.BookingIntegrationTest;
import com.ridebooking.booking.FakePaymentGateway.Mode;
import com.ridebooking.booking.application.payments.stripe.StripeWebhookVerifier;
import com.ridebooking.booking.domain.Payment;
import com.ridebooking.booking.domain.PaymentStatus;
import com.ridebooking.booking.domain.Refund;
import com.ridebooking.booking.domain.RefundStatus;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.ResultActions;

/** Stripe's webhooks finish payments and refunds we never heard back about, safely and exactly once. */
@TestPropertySource(properties = {
        "ridebooking.payments.provider=stripe",
        "ridebooking.payments.stripe.secret-key=sk_test_not_a_real_key",
        "ridebooking.payments.stripe.webhook-secret=whsec_test_secret"})
class StripeWebhookIT extends BookingIntegrationTest {

    final StripeWebhookVerifier signer = new StripeWebhookVerifier("whsec_test_secret");
    final UUID alice = UUID.randomUUID();
    final UUID dave = UUID.randomUUID();
    final UUID admin = UUID.randomUUID();

    private UUID completedTrip() throws Exception {
        UUID ride = startedTrip(alice, dave);
        mvc.perform(post("/bookings/" + ride + "/complete").with(driver(dave))).andExpect(status().isOk());
        return ride;
    }

    private Payment payment(UUID ride) {
        return payments.findByBookingId(ride).orElseThrow();
    }

    private ResultActions send(String json, String signatureHeader) throws Exception {
        var request = post("/webhooks/stripe").contentType(MediaType.APPLICATION_JSON).content(json.getBytes(StandardCharsets.UTF_8));
        if (signatureHeader != null) {
            request = request.header("Stripe-Signature", signatureHeader);
        }
        return mvc.perform(request); // note: no user token. Stripe has none; the signature is the only credential
    }

    private ResultActions sendSigned(String json) throws Exception {
        long t = clock.instant().getEpochSecond();
        return send(json, "t=" + t + ",v1=" + signer.sign(t, json.getBytes(StandardCharsets.UTF_8)));
    }

    private static String paymentEvent(String type, UUID paymentId) {
        return """
                {"id":"evt_%s","type":"%s","data":{"object":{"id":"pi_live_1","object":"payment_intent",
                 "metadata":{"payment_id":"%s"},"last_payment_error":{"message":"Your card was declined."}}}}"""
                .formatted(UUID.randomUUID().toString().substring(0, 8), type, paymentId);
    }

    private static String refundEvent(String type, String status, UUID refundId) {
        return """
                {"id":"evt_%s","type":"%s","data":{"object":{"id":"re_live_1","object":"refund","status":"%s",
                 "metadata":{"refund_id":"%s"},"failure_reason":"expired_or_canceled_card"}}}"""
                .formatted(UUID.randomUUID().toString().substring(0, 8), type, status, refundId);
    }

    // ---- payments ---------------------------------------------------------------------------------------

    @Test
    void aPaymentLeftPendingByAnOutageIsFinishedByTheWebhook() throws Exception {
        gateway.mode(Mode.DOWN);
        UUID ride = completedTrip();
        assertThat(payment(ride).getStatus()).isEqualTo(PaymentStatus.PENDING);

        sendSigned(paymentEvent("payment_intent.succeeded", payment(ride).getId())).andExpect(status().isOk());

        assertThat(payment(ride).getStatus()).isEqualTo(PaymentStatus.SUCCEEDED);
        assertThat(payment(ride).getProviderRef()).isEqualTo("pi_live_1");
        assertThat(invoices.findByBookingId(ride)).isPresent();
    }

    @Test
    void theSameEventDeliveredTwiceChangesNothingTheSecondTime() throws Exception {
        gateway.mode(Mode.DOWN);
        UUID ride = completedTrip();
        String event = paymentEvent("payment_intent.succeeded", payment(ride).getId());

        sendSigned(event).andExpect(status().isOk());
        sendSigned(event).andExpect(status().isOk());

        assertThat(invoices.count()).isEqualTo(1);
        assertThat(outbox.findAll()).filteredOn(e -> e.getPayload().contains("PAYMENT_SUCCEEDED")).hasSize(1);
    }

    @Test
    void aDeclineWeAlreadyRecordedIsNotNotifiedASecondTime() throws Exception {
        gateway.mode(Mode.DECLINE);
        UUID ride = completedTrip();
        assertThat(payment(ride).getStatus()).isEqualTo(PaymentStatus.FAILED);

        sendSigned(paymentEvent("payment_intent.payment_failed", payment(ride).getId())).andExpect(status().isOk());

        assertThat(payment(ride).getAttempts()).isEqualTo(1);
        assertThat(outbox.findAll()).filteredOn(e -> e.getPayload().contains("PAYMENT_FAILED")).hasSize(1);
    }

    @Test
    void aSuccessThatArrivesAfterAnEarlierFailureStillWins() throws Exception {
        gateway.mode(Mode.DECLINE);
        UUID ride = completedTrip();

        sendSigned(paymentEvent("payment_intent.succeeded", payment(ride).getId())).andExpect(status().isOk());

        assertThat(payment(ride).getStatus()).isEqualTo(PaymentStatus.SUCCEEDED);
    }

    @Test
    void aLateFailureNeverUndoesAPaymentThatSucceeded() throws Exception {
        UUID ride = completedTrip();
        assertThat(payment(ride).getStatus()).isEqualTo(PaymentStatus.SUCCEEDED);

        sendSigned(paymentEvent("payment_intent.payment_failed", payment(ride).getId())).andExpect(status().isOk());

        assertThat(payment(ride).getStatus()).isEqualTo(PaymentStatus.SUCCEEDED);
    }

    // ---- refunds ----------------------------------------------------------------------------------------

    private Refund pendingRefund(UUID ride) throws Exception {
        gateway.mode(Mode.DOWN);
        mvc.perform(post("/bookings/" + ride + "/refunds").with(admin(admin)).header("Idempotency-Key", "refund-key-0001")
                .contentType(MediaType.APPLICATION_JSON).content("{\"amount\":20.00,\"reason\":\"Goodwill\"}")).andExpect(status().isCreated());
        gateway.mode(Mode.APPROVE);
        Refund refund = refunds.findAll().get(0);
        assertThat(refund.getStatus()).isEqualTo(RefundStatus.PENDING);
        return refund;
    }

    @Test
    void aPendingRefundIsFinishedByTheWebhookAndGetsItsCreditNote() throws Exception {
        UUID ride = completedTrip();
        Refund pending = pendingRefund(ride);

        sendSigned(refundEvent("refund.updated", "succeeded", pending.getId())).andExpect(status().isOk());
        sendSigned(refundEvent("refund.updated", "succeeded", pending.getId())).andExpect(status().isOk()); // duplicate

        assertThat(refunds.findById(pending.getId()).orElseThrow().getStatus()).isEqualTo(RefundStatus.SUCCEEDED);
        assertThat(creditNotes.findAll()).hasSize(1);
    }

    @Test
    void aRefundStripeFailsReleasesTheMoney() throws Exception {
        UUID ride = completedTrip();
        Refund pending = pendingRefund(ride);
        assertThat(payment(ride).getRefundedAmount()).isEqualByComparingTo("20.00");

        sendSigned(refundEvent("refund.failed", "failed", pending.getId())).andExpect(status().isOk());

        assertThat(refunds.findById(pending.getId()).orElseThrow().getStatus()).isEqualTo(RefundStatus.FAILED);
        assertThat(payment(ride).getRefundedAmount()).isEqualByComparingTo("0");
        assertThat(creditNotes.findAll()).isEmpty();
    }

    @Test
    void aStillPendingRefundEventChangesNothing() throws Exception {
        UUID ride = completedTrip();
        Refund pending = pendingRefund(ride);

        sendSigned(refundEvent("refund.updated", "pending", pending.getId())).andExpect(status().isOk());

        assertThat(refunds.findById(pending.getId()).orElseThrow().getStatus()).isEqualTo(RefundStatus.PENDING);
    }

    // ---- who may call it --------------------------------------------------------------------------------

    @Test
    void aRequestWithoutAValidSignatureIsRefusedAndChangesNothing() throws Exception {
        gateway.mode(Mode.DOWN);
        UUID ride = completedTrip();
        String event = paymentEvent("payment_intent.succeeded", payment(ride).getId());
        long t = clock.instant().getEpochSecond();

        send(event, null).andExpect(status().isBadRequest());
        send(event, "t=" + t + ",v1=" + "0".repeat(64)).andExpect(status().isBadRequest());
        send(event, "t=" + t + ",v1=" + new StripeWebhookVerifier("whsec_someone_else").sign(t, event.getBytes(StandardCharsets.UTF_8)))
                .andExpect(status().isBadRequest());

        assertThat(payment(ride).getStatus()).isEqualTo(PaymentStatus.PENDING);
    }

    @Test
    void aCapturedRequestCannotBeReplayedLater() throws Exception {
        gateway.mode(Mode.DOWN);
        UUID ride = completedTrip();
        String event = paymentEvent("payment_intent.succeeded", payment(ride).getId());
        long t = clock.instant().getEpochSecond();
        String header = "t=" + t + ",v1=" + signer.sign(t, event.getBytes(StandardCharsets.UTF_8));

        clock.advance(Duration.ofMinutes(10));

        send(event, header).andExpect(status().isBadRequest());
        assertThat(payment(ride).getStatus()).isEqualTo(PaymentStatus.PENDING);
    }

    @Test
    void eventsAboutThingsThatAreNotOursAreAcceptedAndIgnored() throws Exception {
        sendSigned(paymentEvent("payment_intent.succeeded", UUID.randomUUID())).andExpect(status().isOk());   // unknown payment
        sendSigned("{\"id\":\"evt_1\",\"type\":\"payment_intent.succeeded\",\"data\":{\"object\":{\"id\":\"pi_1\",\"metadata\":{}}}}")
                .andExpect(status().isOk());                                                                  // no metadata
        sendSigned("{\"id\":\"evt_2\",\"type\":\"customer.created\",\"data\":{\"object\":{}}}").andExpect(status().isOk());

        assertThat(payments.count()).isZero();
    }

    @Test
    void aSignedBodyThatIsNotJsonIsABadRequest() throws Exception {
        sendSigned("this is not json").andExpect(status().isBadRequest());
    }
}
