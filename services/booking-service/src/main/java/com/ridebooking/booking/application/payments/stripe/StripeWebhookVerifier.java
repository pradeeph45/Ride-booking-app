package com.ridebooking.booking.application.payments.stripe;

import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Checks that a webhook really came from Stripe, using the endpoint's signing secret (whsec_...).
 *
 * <p>Stripe sends {@code Stripe-Signature: t=<unix seconds>,v1=<hex>[,v1=<hex>...]} where each v1 is
 * HMAC-SHA256 of {@code "<t>.<raw body>"}. A webhook is accepted only if one v1 matches (compared in constant time)
 * AND the timestamp is recent, so a captured request cannot be replayed later. The check is over the exact raw bytes
 * received: parsing and re-serialising the body first would change them and break the signature.
 */
public class StripeWebhookVerifier {

    /** Stripe's own libraries default to five minutes. */
    public static final Duration TOLERANCE = Duration.ofMinutes(5);

    private final byte[] secret;

    public StripeWebhookVerifier(String signingSecret) {
        this.secret = signingSecret.getBytes(StandardCharsets.UTF_8);
    }

    public boolean verify(byte[] rawBody, String header, Instant now) {
        if (header == null || header.isBlank()) {
            return false;
        }
        Long timestamp = null;
        List<String> candidates = new ArrayList<>();
        for (String part : header.split(",")) {
            String[] kv = part.trim().split("=", 2);
            if (kv.length != 2) {
                continue;
            }
            if (kv[0].equals("t") && timestamp == null) {
                try {
                    timestamp = Long.parseLong(kv[1]);
                } catch (NumberFormatException malformed) {
                    return false;
                }
            } else if (kv[0].equals("v1")) {
                candidates.add(kv[1]);
            }
        }
        if (timestamp == null || candidates.isEmpty()) {
            return false;
        }
        long age = Math.abs(now.getEpochSecond() - timestamp);
        if (age > TOLERANCE.toSeconds()) {
            return false;
        }
        byte[] expected = sign(timestamp, rawBody).getBytes(StandardCharsets.UTF_8);
        boolean match = false;
        for (String candidate : candidates) { // no early exit: the time taken must not depend on which one matched
            match |= MessageDigest.isEqual(expected, candidate.getBytes(StandardCharsets.UTF_8));
        }
        return match;
    }

    /** The signature Stripe would send for this body at this time (also used by tests to build valid requests). */
    public String sign(long timestamp, byte[] rawBody) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            mac.update((timestamp + ".").getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(mac.doFinal(rawBody));
        } catch (NoSuchAlgorithmException | InvalidKeyException e) {
            throw new IllegalStateException("HmacSHA256 is unavailable", e);
        }
    }
}
