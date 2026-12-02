package com.ridebooking.booking.application.payments;

import com.ridebooking.booking.application.CurrentUser;
import com.ridebooking.booking.domain.BookingAccessDeniedException;
import com.ridebooking.booking.domain.RiderPaymentMethod;
import com.ridebooking.booking.domain.RiderPaymentMethodRepository;
import java.time.Clock;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

/**
 * Lets a rider save a card for automatic payment. Two steps, both checked with the provider:
 * <ol>
 *   <li>{@link #begin}: we create the provider customer and a setup session; the app uses the returned client secret
 *       to collect the card directly with the provider.</li>
 *   <li>{@link #confirm}: we ask the provider whether that setup succeeded FOR THIS rider's customer. A rider cannot
 *       register someone else's customer or card, because the customer is created by us and the answer comes from
 *       the provider, not from the request.</li>
 * </ol>
 */
@Service
public class PaymentMethodService {

    private final RiderPaymentMethodRepository methods;
    private final PaymentMethodProvider provider;
    private final Clock clock;

    public PaymentMethodService(RiderPaymentMethodRepository methods, PaymentMethodProvider provider, Clock clock) {
        this.methods = methods;
        this.provider = provider;
        this.clock = clock;
    }

    public PaymentMethodProvider.SetupSession begin(CurrentUser rider) {
        requireRider(rider);
        RiderPaymentMethod saved = methods.findById(rider.id()).orElseGet(() -> createCustomer(rider));
        return provider.beginSetup(saved.getProviderCustomerId());
    }

    /** @throws IllegalArgumentException when the setup is not finished, failed, or is not this rider's */
    public void confirm(CurrentUser rider, String setupId) {
        requireRider(rider);
        RiderPaymentMethod saved = methods.findById(rider.id())
                .orElseThrow(() -> new IllegalArgumentException("Start the card setup first"));
        String paymentMethodId = provider.completeSetup(saved.getProviderCustomerId(), setupId)
                .orElseThrow(() -> new IllegalArgumentException("The card setup is not complete"));
        saved.attach(paymentMethodId, clock.instant());
        methods.save(saved);
    }

    public boolean hasPaymentMethod(CurrentUser rider) {
        return methods.findById(rider.id()).map(RiderPaymentMethod::hasPaymentMethod).orElse(false);
    }

    /** Forgets the saved card on our side: later trips are no longer charged automatically. */
    public void remove(CurrentUser rider) {
        requireRider(rider);
        methods.findById(rider.id()).ifPresent(m -> {
            m.detach(clock.instant());
            methods.save(m);
        });
    }

    /** Two racing first-time requests: the provider hands both the same customer, one insert wins, the other reads it. */
    private RiderPaymentMethod createCustomer(CurrentUser rider) {
        String customerId = provider.createCustomer(rider.id());
        try {
            return methods.saveAndFlush(RiderPaymentMethod.forCustomer(rider.id(), customerId, clock.instant()));
        } catch (DataIntegrityViolationException lostRace) {
            return methods.findById(rider.id()).orElseThrow(() -> lostRace);
        }
    }

    private static void requireRider(CurrentUser user) {
        if (user.role() != CurrentUser.Role.RIDER) {
            throw new BookingAccessDeniedException("Requires role RIDER");
        }
    }
}
