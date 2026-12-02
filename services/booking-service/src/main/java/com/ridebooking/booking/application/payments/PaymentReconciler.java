package com.ridebooking.booking.application.payments;

import com.ridebooking.booking.domain.Payment;
import com.ridebooking.booking.domain.PaymentRepository;
import com.ridebooking.booking.domain.PaymentStatus;
import com.ridebooking.booking.domain.Refund;
import com.ridebooking.booking.domain.RefundRepository;
import com.ridebooking.booking.domain.RefundStatus;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;

/**
 * Finishes payments and refunds whose outcome we never learned (the provider was down or timed out).
 *
 * <p>Safe to run at the same time on several instances, or while a person retries by hand: every attempt reuses the
 * item's idempotency key, so the provider answers with the first result instead of charging or refunding again, and
 * the result is written under a row lock that only the first writer gets to use.
 *
 * <p>Only PENDING items are touched. A FAILED payment was declined by the provider and is the rider's to retry; a
 * FAILED refund is final and needs a new request from an admin.
 */
@Component
public class PaymentReconciler {

    private static final Logger log = LoggerFactory.getLogger(PaymentReconciler.class);

    /** What one pass did. */
    public record Result(int paymentsSettled, int paymentsStillPending, int refundsSettled, int refundsStillPending) { }

    private final PaymentRepository payments;
    private final RefundRepository refunds;
    private final PaymentService paymentService;
    private final RefundService refundService;
    private final ReconciliationProperties props;
    private final Clock clock;

    public PaymentReconciler(PaymentRepository payments, RefundRepository refunds, PaymentService paymentService,
                             RefundService refundService, ReconciliationProperties props, Clock clock) {
        this.payments = payments;
        this.refunds = refunds;
        this.paymentService = paymentService;
        this.refundService = refundService;
        this.props = props;
        this.clock = clock;
    }

    /** One pass. Never throws: a problem with one item is logged and the rest still get their turn. */
    public Result runOnce() {
        Instant now = clock.instant();
        Instant cutoff = now.minus(props.minAge());
        Instant notBefore = now.minus(props.maxAge());
        int paymentsSettled = 0;
        int paymentsPending = 0;
        int refundsSettled = 0;
        int refundsPending = 0;

        List<Payment> stuckPayments = payments.findStuck(PaymentStatus.PENDING, cutoff, notBefore, props.maxPaymentAttempts(),
                PageRequest.of(0, props.batchSize()));
        for (Payment p : stuckPayments) {
            try {
                Payment after = paymentService.settle(p.getBookingId());
                if (after.isSettled()) {
                    paymentsSettled++;
                } else {
                    paymentsPending++;
                }
            } catch (RuntimeException e) {
                paymentsPending++;
                log.warn("Could not reconcile payment {}; it will be tried again", p.getId(), e);
            }
        }

        List<Refund> stuckRefunds = refunds.findStuck(RefundStatus.PENDING, cutoff, notBefore,
                PageRequest.of(0, props.batchSize()));
        for (Refund r : stuckRefunds) {
            try {
                Refund after = refundService.resend(r.getId());
                if (after.getStatus() == RefundStatus.PENDING) {
                    refundsPending++;
                } else {
                    refundsSettled++;
                }
            } catch (RuntimeException e) {
                refundsPending++;
                log.warn("Could not reconcile refund {}; it will be tried again", r.getId(), e);
            }
        }

        int paymentsForAPerson = payments.countNeedingAPerson(PaymentStatus.PENDING, cutoff, notBefore, props.maxPaymentAttempts());
        if (paymentsForAPerson > 0) {
            log.error("{} payment(s) are still PENDING after {} attempts or {} and need a person to check them with the provider",
                    paymentsForAPerson, props.maxPaymentAttempts(), props.maxAge());
        }
        int refundsForAPerson = refunds.countTooOld(RefundStatus.PENDING, cutoff, notBefore);
        if (refundsForAPerson > 0) {
            log.error("{} refund(s) are still PENDING after {} and need a person to check them with the provider",
                    refundsForAPerson, props.maxAge());
        }
        if (paymentsSettled + paymentsPending + refundsSettled + refundsPending > 0) {
            log.info("Reconciliation: payments settled={} pending={}, refunds settled={} pending={}",
                    paymentsSettled, paymentsPending, refundsSettled, refundsPending);
        }
        return new Result(paymentsSettled, paymentsPending, refundsSettled, refundsPending);
    }
}
