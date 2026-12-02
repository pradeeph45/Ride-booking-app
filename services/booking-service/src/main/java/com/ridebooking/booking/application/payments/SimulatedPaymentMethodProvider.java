package com.ridebooking.booking.application.payments;

import java.util.Optional;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** Development stand-in: every setup "succeeds". Used with the simulated gateway only. */
@Component
@ConditionalOnProperty(name = "ridebooking.payments.provider", havingValue = "simulated", matchIfMissing = true)
public class SimulatedPaymentMethodProvider implements PaymentMethodProvider {

    @Override
    public String createCustomer(UUID riderId) {
        return "SIM-CUS-" + riderId.toString().substring(0, 8);
    }

    @Override
    public SetupSession beginSetup(String customerId) {
        String id = "SIM-SETUP-" + UUID.randomUUID().toString().substring(0, 8);
        return new SetupSession(id, "sim-secret-" + id);
    }

    @Override
    public Optional<String> completeSetup(String customerId, String setupId) {
        return setupId.startsWith("SIM-SETUP-") ? Optional.of("SIM-PM-" + setupId.substring(10)) : Optional.empty();
    }
}
