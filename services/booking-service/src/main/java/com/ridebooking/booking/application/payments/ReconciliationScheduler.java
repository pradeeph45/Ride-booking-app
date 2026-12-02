package com.ridebooking.booking.application.payments;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Runs the reconciliation pass on a timer. Off in tests, where the pass is triggered by hand. */
@Component
@ConditionalOnProperty(name = "ridebooking.payments.reconcile.enabled", havingValue = "true", matchIfMissing = true)
class ReconciliationScheduler {

    private static final Logger log = LoggerFactory.getLogger(ReconciliationScheduler.class);

    private final PaymentReconciler reconciler;

    ReconciliationScheduler(PaymentReconciler reconciler) {
        this.reconciler = reconciler;
    }

    @Scheduled(fixedDelayString = "${ridebooking.payments.reconcile.interval:1m}",
            initialDelayString = "${ridebooking.payments.reconcile.interval:1m}")
    void run() {
        try {
            reconciler.runOnce();
        } catch (RuntimeException e) {
            log.warn("Reconciliation pass failed; it will run again", e); // one bad pass must never stop the schedule
        }
    }
}
