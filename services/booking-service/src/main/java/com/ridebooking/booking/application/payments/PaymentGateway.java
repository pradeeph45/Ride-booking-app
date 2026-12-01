package com.ridebooking.booking.application.payments;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * The seam to a real payment provider (Razorpay, Stripe...). Only this interface knows about the provider, so
 * switching means writing one adapter. Card or wallet details never pass through this service: a real adapter
 * charges a payment method the rider saved with the provider.
 *
 * <p>The idempotency key is sent with every charge. If we never learn the outcome (a timeout) and try again with the
 * same key, the provider returns the first result instead of charging twice. A throwing gateway means "outcome
 * unknown", which is different from {@link Declined}.
 */
public interface PaymentGateway {

    Result charge(ChargeRequest request);

    /**
     * Returns money for an earlier charge. Same idempotency rule as a charge: the same key never refunds twice, and a
     * throwing gateway means "outcome unknown", not "declined".
     */
    Result refund(RefundRequest request);

    record ChargeRequest(String idempotencyKey, UUID riderId, BigDecimal amount, String currency) { }

    /** {@code chargeReference} is the provider's reference from the approved charge being refunded. */
    record RefundRequest(String idempotencyKey, String chargeReference, BigDecimal amount, String currency) { }

    sealed interface Result permits Approved, Declined { }

    record Approved(String reference) implements Result { }

    record Declined(String reason) implements Result { }
}
