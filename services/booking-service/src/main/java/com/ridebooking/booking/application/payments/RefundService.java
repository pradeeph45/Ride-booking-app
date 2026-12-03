package com.ridebooking.booking.application.payments;

import com.ridebooking.booking.application.CurrentUser;
import com.ridebooking.booking.application.IdempotencyKey;
import com.ridebooking.booking.application.IdempotencyKeyReusedException;
import com.ridebooking.booking.application.notifications.EventOutbox;
import com.ridebooking.booking.domain.Booking;
import com.ridebooking.booking.domain.BookingAccessDeniedException;
import com.ridebooking.booking.domain.BookingNotFoundException;
import com.ridebooking.booking.domain.BookingRepository;
import com.ridebooking.booking.domain.CreditNote;
import com.ridebooking.booking.domain.CreditNoteRepository;
import com.ridebooking.booking.domain.InvoiceRepository;
import com.ridebooking.booking.domain.Payment;
import com.ridebooking.booking.domain.PaymentKind;
import com.ridebooking.booking.domain.PaymentRepository;
import com.ridebooking.booking.domain.Refund;
import com.ridebooking.booking.domain.RefundNotAllowedException;
import com.ridebooking.booking.domain.RefundRepository;
import com.ridebooking.booking.domain.RefundStatus;
import java.math.BigDecimal;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Returns money to a rider. Admin-only: a refund is a decision a person takes, not something a rider can trigger.
 *
 * <p>Safe against double refunds in layers: the payment row is locked while the refund is decided, the amount is
 * held back ("reserved") on the payment BEFORE the provider is called so two refunds can never add up to more than
 * was paid, the caller's Idempotency-Key makes a retried request return the same refund, and the provider gets the
 * refund's own id as its idempotency key. As with charging, the provider call happens outside any transaction.
 *
 * <p>If the provider cannot be reached the refund stays PENDING with its money held back; repeating the same request
 * (same Idempotency-Key) asks the provider again, and the provider's key makes that safe.
 */
@Service
public class RefundService {

    private static final Logger log = LoggerFactory.getLogger(RefundService.class);

    private final BookingRepository bookings;
    private final PaymentRepository payments;
    private final RefundRepository refunds;
    private final InvoiceRepository invoices;
    private final CreditNoteRepository creditNotes;
    private final EventOutbox events;
    private final PaymentGateway gateway;
    private final Clock clock;
    private final TransactionTemplate tx;

    public RefundService(BookingRepository bookings, PaymentRepository payments, RefundRepository refunds,
                         InvoiceRepository invoices, CreditNoteRepository creditNotes, EventOutbox events,
                         PaymentGateway gateway, Clock clock, PlatformTransactionManager txManager) {
        this.bookings = bookings;
        this.payments = payments;
        this.refunds = refunds;
        this.invoices = invoices;
        this.creditNotes = creditNotes;
        this.events = events;
        this.gateway = gateway;
        this.clock = clock;
        this.tx = new TransactionTemplate(txManager);
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public record Outcome(Refund refund, boolean replayed) { }

    /** What the first step decided: the refund row, the provider reference to refund against, and whether it already existed. */
    private record Reserved(Refund refund, String chargeReference, boolean replayed) { }

    /**
     * @param amount null refunds everything still refundable; otherwise a positive amount up to that
     * @throws RefundNotAllowedException when nothing was paid, nothing is left, or the amount is too big
     */
    public Outcome refund(UUID bookingId, BigDecimal amount, String reason, String idempotencyKey, CurrentUser admin) {
        if (admin.role() != CurrentUser.Role.ADMIN) {
            throw new BookingAccessDeniedException("Requires role ADMIN");
        }
        String key = IdempotencyKey.validated(idempotencyKey);
        if (key == null) {
            throw new IllegalArgumentException("An Idempotency-Key header is required to refund");
        }
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("A reason is required");
        }
        BigDecimal requested = amount == null ? null : normalise(amount);

        Reserved reserved = tx.execute(status -> reserve(bookingId, requested, reason.strip(), key, admin));
        Refund refund = reserved.refund();
        if (refund.getStatus() == RefundStatus.PENDING) {
            refund = send(refund, reserved.chargeReference());
        }
        return new Outcome(refund, reserved.replayed());
    }

    /**
     * Asks the provider again about a refund that is still PENDING (used by the reconciliation job). The provider gets
     * the same key as before, so this can never refund twice. A refund that already has an outcome is returned as is.
     */
    Refund resend(UUID refundId) {
        Refund refund = refunds.findById(refundId).orElseThrow();
        if (refund.getStatus() != RefundStatus.PENDING) {
            return refund;
        }
        Payment payment = payments.findById(refund.getPaymentId()).orElseThrow();
        return send(refund, payment.getProviderRef());
    }

    /**
     * The provider told us a refund outcome on its own (a webhook). Same locked write as our own attempts; a refund
     * that already has an outcome is not changed.
     *
     * @return the refund, or null if we have no such refund
     */
    public Refund applyOutcome(UUID refundId, PaymentGateway.Result outcome) {
        if (!refunds.existsById(refundId)) {
            return null;
        }
        return tx.execute(status -> record(refundId, outcome));
    }

    /** The credit notes on a trip, for the rider of that trip. */
    public List<CreditNote> creditNotesFor(UUID bookingId, CurrentUser rider) {
        bookings.findById(bookingId).filter(b -> rider.id().equals(b.getRiderId())).orElseThrow(BookingNotFoundException::new);
        return creditNotes.findByBookingIdOrderByIssuedAtAsc(bookingId);
    }

    /**
     * Inside the same transaction as the refund's result, so a succeeded refund on an invoiced trip always has its
     * credit note and a credit note never exists for a refund that did not succeed. A cancellation fee has no
     * invoice, so it has no credit note either.
     */
    private void issueCreditNote(Payment payment, Refund refund, java.time.Instant now) {
        if (payment.getKind() != PaymentKind.TRIP_FARE || creditNotes.findByRefundId(refund.getId()).isPresent()) {
            return;
        }
        invoices.findByBookingId(refund.getBookingId()).ifPresent(invoice -> {
            creditNotes.bumpCounter();
            String number = String.format("CN-%06d", creditNotes.lastInsertId());
            creditNotes.saveAndFlush(CreditNote.issue(number, invoice, refund, now));
        });
    }

    /** The refunds on a trip, for the rider of that trip. Trips that are not yours look like they do not exist. */
    public List<Refund> refundsFor(UUID bookingId, CurrentUser rider) {
        bookings.findById(bookingId).filter(b -> rider.id().equals(b.getRiderId())).orElseThrow(BookingNotFoundException::new);
        return refunds.findByBookingIdOrderByCreatedAtAsc(bookingId);
    }

    private static BigDecimal normalise(BigDecimal amount) {
        if (amount.signum() <= 0 || amount.stripTrailingZeros().scale() > 2) {
            throw new IllegalArgumentException("Refund amount must be positive, with at most two decimals");
        }
        return amount.setScale(2);
    }

    /** Under the payment's row lock: replay an existing refund, or check the amount and hold it back. */
    private Reserved reserve(UUID bookingId, BigDecimal requested, String reason, String key, CurrentUser admin) {
        Booking booking = bookings.findById(bookingId).orElseThrow(BookingNotFoundException::new);
        Payment payment = payments.lockByBookingId(bookingId)
                .orElseThrow(() -> new RefundNotAllowedException("This trip has not been paid for"));

        var existing = refunds.findByPaymentIdAndIdempotencyKey(payment.getId(), key);
        if (existing.isPresent()) {
            Refund r = existing.get();
            boolean sameRequest = (requested == null || requested.compareTo(r.getAmount()) == 0) && reason.equals(r.getReason());
            if (!sameRequest) {
                throw new IdempotencyKeyReusedException();
            }
            return new Reserved(r, payment.getProviderRef(), true);
        }
        if (!payment.isSettled()) {
            throw new RefundNotAllowedException("This trip has not been paid for");
        }
        BigDecimal available = payment.refundable();
        if (available.signum() <= 0) {
            throw new RefundNotAllowedException("This payment has already been fully refunded");
        }
        BigDecimal part = requested == null ? available : requested;
        if (part.compareTo(available) > 0) {
            throw new RefundNotAllowedException("Only " + available.toPlainString() + " " + payment.getCurrency() + " can still be refunded");
        }
        var now = clock.instant();
        payment.reserveRefund(part, now);
        payments.saveAndFlush(payment);
        Refund refund = refunds.saveAndFlush(Refund.request(payment, part, reason, key, admin.id(), now));
        log.info("Refund {} of {} reserved on payment {} by admin {}", refund.getId(), part, payment.getId(), admin.id());
        return new Reserved(refund, payment.getProviderRef(), false);
    }

    /** Asks the provider (no transaction open) and records the answer. An unreachable provider leaves the refund PENDING. */
    private Refund send(Refund refund, String chargeReference) {
        PaymentGateway.Result result;
        try {
            result = gateway.refund(new PaymentGateway.RefundRequest(
                    refund.getId().toString(), chargeReference, refund.getAmount(), refund.getCurrency()));
        } catch (RuntimeException e) {
            log.warn("Payment provider failed for refund {}; the outcome is unknown, repeat the request to retry", refund.getId(), e);
            return refund;
        }
        return tx.execute(status -> record(refund.getId(), result));
    }

    /** Payment first, then refund: the same lock order as {@link #reserve}. Writes the answer once; a second writer sees it settled. */
    private Refund record(UUID refundId, PaymentGateway.Result result) {
        UUID bookingId = refunds.findById(refundId).orElseThrow().getBookingId();
        Payment payment = payments.lockByBookingId(bookingId).orElseThrow();
        Refund refund = refunds.lockById(refundId).orElseThrow();
        var now = clock.instant();
        switch (result) {
            case PaymentGateway.Approved a -> {
                if (refund.succeeded(a.reference(), now)) {
                    Booking booking = bookings.findById(refund.getBookingId()).orElseThrow(BookingNotFoundException::new);
                    events.paymentRefunded(booking, refund.getAmount());
                    issueCreditNote(payment, refund, now);
                }
            }
            case PaymentGateway.Declined d -> {
                if (refund.failed(d.reason(), now)) {
                    payment.releaseRefund(refund.getAmount(), now); // the money is refundable again
                    payments.saveAndFlush(payment);
                }
            }
        }
        return refunds.saveAndFlush(refund);
    }
}
