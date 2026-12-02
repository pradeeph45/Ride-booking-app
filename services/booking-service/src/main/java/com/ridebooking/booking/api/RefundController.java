package com.ridebooking.booking.api;

import com.ridebooking.booking.api.dto.CreditNoteResponse;
import com.ridebooking.booking.api.dto.RefundRequest;
import com.ridebooking.booking.api.dto.RefundResponse;
import com.ridebooking.booking.application.CurrentUser;
import com.ridebooking.booking.application.payments.RefundService;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/** Admins issue refunds; the rider of a trip can see what was refunded to them. */
@RestController
public class RefundController {

    private final RefundService service;

    public RefundController(RefundService service) {
        this.service = service;
    }

    /**
     * Refund a trip's payment, in full or in part. The Idempotency-Key is required: repeating the same request
     * returns the same refund (200 with Idempotent-Replayed) and never refunds twice.
     */
    @PostMapping("/bookings/{id}/refunds")
    public ResponseEntity<RefundResponse> refund(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
                                                 @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                                                 @Valid @RequestBody RefundRequest request) {
        RefundService.Outcome outcome = service.refund(id, request.amount(), request.reason(), idempotencyKey, CurrentUser.from(jwt));
        RefundResponse body = RefundResponse.from(outcome.refund());
        return outcome.replayed()
                ? ResponseEntity.ok().header("Idempotent-Replayed", "true").body(body)
                : ResponseEntity.status(HttpStatus.CREATED).body(body);
    }

    /** Credit notes on my trip, oldest first: one for each refund of an invoiced fare. */
    @GetMapping("/bookings/{id}/credit-notes")
    public List<CreditNoteResponse> creditNotes(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return service.creditNotesFor(id, CurrentUser.from(jwt)).stream().map(CreditNoteResponse::from).toList();
    }

    /** Refunds on my trip, oldest first. */
    @GetMapping("/bookings/{id}/refunds")
    public List<RefundResponse> refunds(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return service.refundsFor(id, CurrentUser.from(jwt)).stream().map(RefundResponse::from).toList();
    }
}
