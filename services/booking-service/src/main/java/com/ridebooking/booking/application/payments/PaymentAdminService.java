package com.ridebooking.booking.application.payments;

import com.ridebooking.booking.application.CurrentUser;
import com.ridebooking.booking.domain.BookingAccessDeniedException;
import com.ridebooking.booking.domain.Payment;
import com.ridebooking.booking.domain.PaymentRepository;
import com.ridebooking.booking.domain.PaymentStatus;
import com.ridebooking.booking.domain.Refund;
import com.ridebooking.booking.domain.RefundRepository;
import com.ridebooking.booking.domain.RefundStatus;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

/** What an admin needs to look after money: recent payments and refunds, and a "check stuck items now" button. */
@Service
public class PaymentAdminService {

    private static final Logger log = LoggerFactory.getLogger(PaymentAdminService.class);
    private static final int MAX_LIMIT = 100;

    private final PaymentRepository payments;
    private final RefundRepository refunds;
    private final PaymentReconciler reconciler;

    public PaymentAdminService(PaymentRepository payments, RefundRepository refunds, PaymentReconciler reconciler) {
        this.payments = payments;
        this.refunds = refunds;
        this.reconciler = reconciler;
    }

    /** @param status null for all statuses */
    public List<Payment> payments(CurrentUser admin, PaymentStatus status, int limit) {
        requireAdmin(admin);
        return payments.findForAdmin(status, PageRequest.of(0, clamp(limit)));
    }

    /** @param status null for all statuses */
    public List<Refund> refunds(CurrentUser admin, RefundStatus status, int limit) {
        requireAdmin(admin);
        return refunds.findForAdmin(status, PageRequest.of(0, clamp(limit)));
    }

    /** Runs the same pass the timer runs. Safe to press at any time: attempts reuse their idempotency keys. */
    public PaymentReconciler.Result reconcileNow(CurrentUser admin) {
        requireAdmin(admin);
        log.info("Admin {} started a reconciliation pass", admin.id());
        return reconciler.runOnce();
    }

    private static int clamp(int limit) {
        return Math.max(1, Math.min(limit, MAX_LIMIT));
    }

    private static void requireAdmin(CurrentUser user) {
        if (user.role() != CurrentUser.Role.ADMIN) {
            throw new BookingAccessDeniedException("Requires role ADMIN");
        }
    }
}
