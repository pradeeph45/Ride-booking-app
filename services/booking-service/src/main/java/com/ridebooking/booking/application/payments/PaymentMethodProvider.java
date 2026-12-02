package com.ridebooking.booking.application.payments;

import java.util.Optional;
import java.util.UUID;

/**
 * The provider side of "save a card for later": we create the customer and a setup session, the app lets the rider
 * enter the card directly with the provider (so card data never touches us), then we ask the provider whether the
 * setup really succeeded for THIS customer.
 */
public interface PaymentMethodProvider {

    /** Creates the provider customer for a rider. Repeating it for the same rider returns the same customer. */
    String createCustomer(UUID riderId);

    /** Starts a card-saving session for the customer. The client secret goes to the app; it is not stored. */
    SetupSession beginSetup(String customerId);

    /**
     * @return the saved payment method id, but only if the setup finished and belongs to {@code customerId};
     *         empty if it is unfinished, failed, or belongs to someone else
     */
    Optional<String> completeSetup(String customerId, String setupId);

    record SetupSession(String setupId, String clientSecret) { }
}
