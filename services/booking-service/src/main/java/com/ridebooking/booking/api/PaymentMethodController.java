package com.ridebooking.booking.api;

import com.ridebooking.booking.application.CurrentUser;
import com.ridebooking.booking.application.payments.PaymentMethodProvider;
import com.ridebooking.booking.application.payments.PaymentMethodService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** A rider saves a card with the payment provider (never with us) so trips can be paid automatically. */
@RestController
@RequestMapping("/payments/method")
public class PaymentMethodController {

    public record ConfirmRequest(@NotBlank @Size(max = 100) String setupId) { }

    private final PaymentMethodService service;

    public PaymentMethodController(PaymentMethodService service) {
        this.service = service;
    }

    /** Step 1: returns what the app needs to collect the card directly with the provider. */
    @PostMapping("/setup")
    public Map<String, String> setup(@AuthenticationPrincipal Jwt jwt) {
        PaymentMethodProvider.SetupSession s = service.begin(CurrentUser.from(jwt));
        return Map.of("setupId", s.setupId(), "clientSecret", s.clientSecret());
    }

    /** Step 2: after the app finished the provider's form, we verify with the provider and save the result. */
    @PostMapping("/confirm")
    public Map<String, Boolean> confirm(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody ConfirmRequest request) {
        service.confirm(CurrentUser.from(jwt), request.setupId());
        return Map.of("saved", true);
    }

    @GetMapping
    public Map<String, Boolean> status(@AuthenticationPrincipal Jwt jwt) {
        return Map.of("saved", service.hasPaymentMethod(CurrentUser.from(jwt)));
    }

    @DeleteMapping
    public ResponseEntity<Void> remove(@AuthenticationPrincipal Jwt jwt) {
        service.remove(CurrentUser.from(jwt));
        return ResponseEntity.noContent().build();
    }
}
