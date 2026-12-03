package com.ridebooking.booking.application.payments.stripe;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import org.junit.jupiter.api.Test;

/** A webhook is trusted only with a valid, recent signature over the exact body. */
class StripeWebhookVerifierTest {

    static final Instant NOW = Instant.parse("2026-06-01T10:00:00Z");
    final StripeWebhookVerifier verifier = new StripeWebhookVerifier("whsec_test_secret");
    final byte[] body = "{\"id\":\"evt_1\",\"type\":\"payment_intent.succeeded\"}".getBytes(StandardCharsets.UTF_8);
    final long t = NOW.getEpochSecond();

    private String header(long timestamp, String... v1) {
        return "t=" + timestamp + ",v1=" + String.join(",v1=", v1);
    }

    @Test
    void aCorrectlySignedRecentRequestIsAccepted() {
        assertThat(verifier.verify(body, header(t, verifier.sign(t, body)), NOW)).isTrue();
    }

    @Test
    void anyOneOfSeveralSignaturesMayMatch() {
        // Stripe sends two v1 values while a signing secret is being rotated
        assertThat(verifier.verify(body, header(t, "deadbeef", verifier.sign(t, body)), NOW)).isTrue();
        assertThat(verifier.verify(body, header(t, verifier.sign(t, body), "deadbeef"), NOW)).isTrue();
    }

    @Test
    void aChangedBodyIsRejected() {
        String good = header(t, verifier.sign(t, body));

        assertThat(verifier.verify("{\"id\":\"evt_1\",\"type\":\"other\"}".getBytes(StandardCharsets.UTF_8), good, NOW)).isFalse();
    }

    @Test
    void theWrongSecretIsRejected() {
        String forged = header(t, new StripeWebhookVerifier("whsec_someone_else").sign(t, body));

        assertThat(verifier.verify(body, forged, NOW)).isFalse();
    }

    @Test
    void aTimestampSwappedAfterSigningIsRejected() {
        String signedAtT = verifier.sign(t, body);

        assertThat(verifier.verify(body, header(t + 1, signedAtT), NOW)).isFalse();
    }

    @Test
    void anOldRequestIsRejectedSoCapturedOnesCannotBeReplayed() {
        long old = t - 6 * 60;

        assertThat(verifier.verify(body, header(old, verifier.sign(old, body)), NOW)).isFalse();
    }

    @Test
    void aRequestJustInsideTheToleranceIsAccepted() {
        long edge = t - 4 * 60;

        assertThat(verifier.verify(body, header(edge, verifier.sign(edge, body)), NOW)).isTrue();
    }

    @Test
    void aTimestampFromTheFutureIsRejectedToo() {
        long future = t + 6 * 60;

        assertThat(verifier.verify(body, header(future, verifier.sign(future, body)), NOW)).isFalse();
    }

    @Test
    void missingOrMalformedHeadersAreRejected() {
        assertThat(verifier.verify(body, null, NOW)).isFalse();
        assertThat(verifier.verify(body, "", NOW)).isFalse();
        assertThat(verifier.verify(body, "garbage", NOW)).isFalse();
        assertThat(verifier.verify(body, "t=abc,v1=deadbeef", NOW)).isFalse();
        assertThat(verifier.verify(body, "t=" + t, NOW)).isFalse();                       // no signature at all
        assertThat(verifier.verify(body, "v1=" + verifier.sign(t, body), NOW)).isFalse(); // no timestamp
    }

    @Test
    void anOldStyleV0SignatureAloneIsNotEnough() {
        assertThat(verifier.verify(body, "t=" + t + ",v0=" + verifier.sign(t, body), NOW)).isFalse();
    }
}
