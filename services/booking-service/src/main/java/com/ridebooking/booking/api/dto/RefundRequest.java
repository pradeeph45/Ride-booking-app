package com.ridebooking.booking.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

/** Leave {@code amount} out to refund everything that is still refundable. */
public record RefundRequest(
        BigDecimal amount,
        @NotBlank(message = "A reason is required") @Size(max = 200, message = "Reason must be at most 200 characters") String reason) {
}
