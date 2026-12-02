package com.ridebooking.booking.api;

import com.ridebooking.booking.api.dto.AdminPaymentResponse;
import com.ridebooking.booking.api.dto.RefundResponse;
import com.ridebooking.booking.application.CurrentUser;
import com.ridebooking.booking.application.payments.PaymentAdminService;
import com.ridebooking.booking.application.payments.PaymentReconciler;
import com.ridebooking.booking.domain.PaymentStatus;
import com.ridebooking.booking.domain.RefundStatus;
import java.util.List;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Admin-only (enforced in SecurityConfig and again in the service): look at money, and nudge stuck items. */
@RestController
@RequestMapping("/admin")
public class AdminPaymentController {

    private final PaymentAdminService service;

    public AdminPaymentController(PaymentAdminService service) {
        this.service = service;
    }

    /** Recent payments, newest first. Filter with ?status=PENDING|SUCCEEDED|FAILED. */
    @GetMapping("/payments")
    public List<AdminPaymentResponse> payments(@AuthenticationPrincipal Jwt jwt, @RequestParam(required = false) PaymentStatus status,
                                               @RequestParam(defaultValue = "50") int limit) {
        return service.payments(CurrentUser.from(jwt), status, limit).stream().map(AdminPaymentResponse::from).toList();
    }

    /** Recent refunds, newest first. Filter with ?status=PENDING|SUCCEEDED|FAILED. */
    @GetMapping("/refunds")
    public List<RefundResponse> refunds(@AuthenticationPrincipal Jwt jwt, @RequestParam(required = false) RefundStatus status,
                                        @RequestParam(defaultValue = "50") int limit) {
        return service.refunds(CurrentUser.from(jwt), status, limit).stream().map(RefundResponse::from).toList();
    }

    /** Re-check stuck (PENDING) payments and refunds with the provider now, instead of waiting for the timer. */
    @PostMapping("/reconcile")
    public PaymentReconciler.Result reconcile(@AuthenticationPrincipal Jwt jwt) {
        return service.reconcileNow(CurrentUser.from(jwt));
    }
}
