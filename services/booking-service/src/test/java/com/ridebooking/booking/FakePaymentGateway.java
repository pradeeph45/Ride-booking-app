package com.ridebooking.booking;

import com.ridebooking.booking.application.payments.PaymentGateway;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Stands in for the payment provider. Like a real one it answers the same way to the same idempotency key, so a
 * retried charge is not a second charge. Tests can make it decline, or fail as if the network were down.
 */
public class FakePaymentGateway implements PaymentGateway {

    public enum Mode { APPROVE, DECLINE, DOWN }

    private volatile Mode mode = Mode.APPROVE;
    private final Map<String, String> approvedByKey = new ConcurrentHashMap<>();
    private final AtomicInteger calls = new AtomicInteger();

    public void mode(Mode mode) {
        this.mode = mode;
    }

    /** How many times the provider was called at all. */
    public int calls() {
        return calls.get();
    }

    /** How many different charges the provider really made (same key twice is one charge). */
    public int distinctCharges() {
        return approvedByKey.size();
    }

    public void clear() {
        mode = Mode.APPROVE;
        approvedByKey.clear();
        calls.set(0);
    }

    @Override
    public Result charge(ChargeRequest request) {
        calls.incrementAndGet();
        return switch (mode) {
            case DOWN -> throw new IllegalStateException("provider unreachable");
            case DECLINE -> new Declined("Card declined");
            case APPROVE -> new Approved(approvedByKey.computeIfAbsent(request.idempotencyKey(), k -> "FAKE-" + k.substring(0, 8)));
        };
    }
}
