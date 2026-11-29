package com.ridebooking.booking.api;

import com.ridebooking.booking.api.dto.InvoiceResponse;
import com.ridebooking.booking.api.dto.PaymentResponse;
import com.ridebooking.booking.application.CurrentUser;
import com.ridebooking.booking.application.payments.PaymentService;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The rider pays for completed trips and gets an invoice. Only the rider of a trip can see its payment. */
@RestController
public class PaymentController {

    private final PaymentService service;

    public PaymentController(PaymentService service) {
        this.service = service;
    }

    /** The payment for this trip, or 204 if none exists yet. */
    @GetMapping("/bookings/{id}/payment")
    public ResponseEntity<PaymentResponse> payment(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return service.paymentFor(id, CurrentUser.from(jwt))
                .map(p -> ResponseEntity.ok(PaymentResponse.from(p)))
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    /**
     * Pay (again). Safe to call repeatedly: a trip that is already paid answers 200 with Idempotent-Replayed and is
     * never charged a second time.
     */
    @PostMapping("/bookings/{id}/payment/retry")
    public ResponseEntity<PaymentResponse> retry(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        PaymentService.Outcome outcome = service.retry(id, CurrentUser.from(jwt));
        ResponseEntity.BodyBuilder ok = ResponseEntity.ok();
        if (outcome.replayed()) {
            ok.header("Idempotent-Replayed", "true");
        }
        return ok.body(PaymentResponse.from(outcome.payment()));
    }

    /** The invoice, or 204 until the trip is paid. */
    @GetMapping("/bookings/{id}/invoice")
    public ResponseEntity<InvoiceResponse> invoice(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return service.invoiceFor(id, CurrentUser.from(jwt))
                .map(i -> ResponseEntity.ok(InvoiceResponse.from(i)))
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    /** My recent payments, newest first. */
    @GetMapping("/payments/me")
    public List<PaymentResponse> mine(@AuthenticationPrincipal Jwt jwt, @RequestParam(defaultValue = "20") int limit) {
        return service.history(CurrentUser.from(jwt), limit).stream().map(PaymentResponse::from).toList();
    }
}
