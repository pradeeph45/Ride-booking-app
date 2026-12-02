package com.ridebooking.booking.application.payments;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * A pretend provider for development: approves every charge (or declines above a configured amount, to try the
 * failure path). Same idempotency key, same answer, like a real provider. Replace with a real adapter for production.
 */
@Component
@ConditionalOnProperty(name = "ridebooking.payments.provider", havingValue = "simulated", matchIfMissing = true)
public class SimulatedPaymentGateway implements PaymentGateway {

    private final PaymentProperties props;

    public SimulatedPaymentGateway(PaymentProperties props) {
        this.props = props;
    }

    @Override
    public Result refund(RefundRequest request) {
        String key = request.idempotencyKey();
        return new Approved("SIM-RF-" + key.substring(0, Math.min(8, key.length())));
    }

    @Override
    public Result charge(ChargeRequest request) {
        if (props.simulatedDeclineOver() != null && request.amount().compareTo(props.simulatedDeclineOver()) > 0) {
            return new Declined("Declined by the simulated provider");
        }
        String key = request.idempotencyKey();
        return new Approved("SIM-" + key.substring(0, Math.min(8, key.length())));
    }
}
