package com.ridebooking.booking.application.payments;

import com.ridebooking.booking.application.CurrentUser;
import com.ridebooking.booking.application.notifications.EventOutbox;
import com.ridebooking.booking.domain.Booking;
import com.ridebooking.booking.domain.BookingNotFoundException;
import com.ridebooking.booking.domain.BookingRepository;
import com.ridebooking.booking.domain.BookingStatus;
import com.ridebooking.booking.domain.Invoice;
import com.ridebooking.booking.domain.InvoiceRepository;
import com.ridebooking.booking.domain.Payment;
import com.ridebooking.booking.domain.PaymentKind;
import com.ridebooking.booking.domain.PaymentNotAllowedException;
import com.ridebooking.booking.domain.PaymentRepository;
import com.ridebooking.booking.domain.PaymentStatus;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Charges the rider for a completed trip and issues the invoice.
 *
 * <p>Double charges are prevented in layers: one payment row per trip (unique booking id), the same idempotency key
 * on every call to the provider, and a row lock while the result is recorded. The call to the provider happens
 * OUTSIDE any database transaction, so a slow provider never holds a lock. The payment and its invoice are written
 * in one transaction: a paid trip always has an invoice and an invoice never exists for an unpaid trip.
 *
 * <p>Every step runs in its own transaction (REQUIRES_NEW) because the automatic charge is started from the
 * after-commit hook of {@code complete}, where the trip transaction is already over.
 */
@Service
public class PaymentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);

    private final BookingRepository bookings;
    private final PaymentRepository payments;
    private final InvoiceRepository invoices;
    private final EventOutbox events;
    private final PaymentGateway gateway;
    private final PaymentProperties props;
    private final Clock clock;
    private final TransactionTemplate tx;

    public PaymentService(BookingRepository bookings, PaymentRepository payments, InvoiceRepository invoices,
                          EventOutbox events, PaymentGateway gateway, PaymentProperties props, Clock clock, PlatformTransactionManager txManager) {
        this.bookings = bookings;
        this.payments = payments;
        this.invoices = invoices;
        this.events = events;
        this.gateway = gateway;
        this.props = props;
        this.clock = clock;
        this.tx = new TransactionTemplate(txManager);
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public record Outcome(Payment payment, boolean replayed) { }

    /**
     * Automatic charge right after the trip completes (or a ride is cancelled with a fee). It never throws: a payment problem must not undo or fail a
     * trip that really happened. Whatever goes wrong, the rider can retry from the app.
     */
    public void collectAfterCompletion(UUID bookingId) {
        try {
            settle(bookingId);
        } catch (RuntimeException e) {
            log.warn("Automatic payment for booking {} did not finish; the rider can retry", bookingId, e);
        }
    }

    /** The rider asks to pay again (after a decline, or because nothing happened). Paying twice is impossible. */
    public Outcome retry(UUID bookingId, CurrentUser rider) {
        Booking booking = ownTrip(bookingId, rider);
        if (!isPayable(booking)) {
            throw new PaymentNotAllowedException();
        }
        Optional<Payment> existing = payments.findByBookingId(bookingId);
        if (existing.isPresent() && existing.get().isSettled()) {
            return new Outcome(existing.get(), true);
        }
        return new Outcome(settle(bookingId), false);
    }

    /**
     * The provider told us an outcome on its own (a webhook), for example for a charge whose answer we never received.
     * Written through the same locked path as our own attempts, so whoever learns the result first wins and repeats
     * change nothing.
     *
     * @return the payment, or null if we have no such payment
     */
    public Payment applyProviderOutcome(UUID paymentId, PaymentGateway.Result outcome) {
        Payment payment = payments.findById(paymentId).orElse(null);
        if (payment == null) {
            return null;
        }
        if (outcome instanceof PaymentGateway.Declined && payment.getStatus() == PaymentStatus.FAILED) {
            return payment; // we already recorded this decline from our own call: do not notify the rider twice
        }
        return record(payment.getBookingId(), outcome, null);
    }

    /** The payment for this trip, if one exists yet. Trips that are not yours look like they do not exist. */
    public Optional<Payment> paymentFor(UUID bookingId, CurrentUser rider) {
        ownTrip(bookingId, rider);
        return payments.findByBookingId(bookingId);
    }

    public Optional<Invoice> invoiceFor(UUID bookingId, CurrentUser rider) {
        ownTrip(bookingId, rider);
        return invoices.findByBookingId(bookingId);
    }

    public List<Payment> history(CurrentUser rider, int limit) {
        return payments.findByRiderIdOrderByCreatedAtDesc(rider.id(), PageRequest.of(0, Math.max(1, Math.min(limit, 50))));
    }

    private Booking ownTrip(UUID bookingId, CurrentUser rider) {
        return bookings.findById(bookingId).filter(b -> rider.id().equals(b.getRiderId())).orElseThrow(BookingNotFoundException::new);
    }

    /** A completed trip owes its fare; a cancelled ride owes its cancellation fee, if it has one. */
    private static boolean isPayable(Booking b) {
        return b.getStatus() == BookingStatus.COMPLETED
                || (b.getStatus() == BookingStatus.CANCELLED || b.getStatus() == BookingStatus.NO_SHOW)
                && b.getCancellationFee() != null && b.getCancellationFee().signum() > 0;
    }

    // ---- the charge ---------------------------------------------------------------------------------------

    Payment settle(UUID bookingId) {
        Payment payment = ensurePayment(bookingId);
        if (payment.isSettled()) {
            return payment;
        }
        PaymentGateway.Result result;
        String problem = null;
        try {
            result = gateway.charge(new PaymentGateway.ChargeRequest(
                    payment.getId().toString(), payment.getRiderId(), payment.getAmount(), payment.getCurrency()));
        } catch (RuntimeException e) {
            log.warn("Payment provider failed for booking {}; the outcome is unknown", bookingId, e);
            result = null;
            problem = "The payment provider could not be reached";
        }
        return record(bookingId, result, problem);
    }

    /** Finds the trip payment, creating it on first use. Two racers: one insert wins, the other reads it. */
    private Payment ensurePayment(UUID bookingId) {
        try {
            return tx.execute(status -> payments.findByBookingId(bookingId).orElseGet(() -> {
                Booking booking = bookings.findById(bookingId).orElseThrow(BookingNotFoundException::new);
                if (!isPayable(booking)) {
                    throw new PaymentNotAllowedException();
                }
                Payment p = booking.getStatus() == BookingStatus.COMPLETED
                        ? Payment.forTrip(booking, clock.instant())
                        : Payment.forCancellationFee(booking, clock.instant());
                return payments.saveAndFlush(p);
            }));
        } catch (DataIntegrityViolationException lostRace) {
            return tx.execute(status -> payments.findByBookingId(bookingId).orElseThrow(() -> lostRace));
        }
    }

    /** Writes the provider's answer (and the invoice, on success) under a row lock, so attempts cannot overwrite each other. */
    private Payment record(UUID bookingId, PaymentGateway.Result result, String problem) {
        return tx.execute(status -> {
            Payment payment = payments.lockByBookingId(bookingId).orElseThrow(BookingNotFoundException::new);
            if (payment.isSettled()) {
                return payment; // another attempt got there first
            }
            Booking booking = bookings.findById(bookingId).orElseThrow(BookingNotFoundException::new);
            var now = clock.instant();
            switch (result) {
                case PaymentGateway.Approved a -> {
                    payment.succeeded(a.reference(), now);
                    // only a trip fare is invoiced; a cancellation fee is shown on the payment itself
                    String number = payment.getKind() == PaymentKind.TRIP_FARE ? issueInvoice(booking) : null;
                    events.paymentSucceeded(booking, payment.getAmount(), number);
                }
                case PaymentGateway.Declined d -> {
                    payment.declined(d.reason(), now);
                    events.paymentFailed(booking, payment.getAmount());
                }
                case null -> payment.unknown(problem, now);
            }
            return payments.saveAndFlush(payment);
        });
    }

    /** Returns the invoice number; an existing invoice is kept, never reissued. */
    private String issueInvoice(Booking booking) {
        var existing = invoices.findByBookingId(booking.getId());
        if (existing.isPresent()) {
            return existing.get().getInvoiceNumber();
        }
        invoices.bumpCounter();
        String number = String.format("INV-%06d", invoices.lastInsertId());
        invoices.saveAndFlush(Invoice.issue(number, booking, props.taxRate(), clock.instant()));
        return number;
    }
}
