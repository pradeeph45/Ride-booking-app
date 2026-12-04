package com.ridebooking.booking.api.dto;

import com.ridebooking.booking.application.ParcelOrder;
import com.ridebooking.booking.domain.ParcelSize;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

/** The parcel part of a booking request. Present = this is a delivery, absent = an ordinary ride. */
public record ParcelRequest(
        @NotBlank @Size(max = 80) String senderName,
        @NotBlank @Pattern(regexp = "^\\+?[0-9]{7,15}$", message = "must be 7 to 15 digits") String senderPhone,
        @NotBlank @Size(max = 80) String receiverName,
        @NotBlank @Pattern(regexp = "^\\+?[0-9]{7,15}$", message = "must be 7 to 15 digits") String receiverPhone,
        @NotNull ParcelSize size,
        @NotNull @DecimalMin("0.1") @DecimalMax("30") BigDecimal weightKg,
        @NotBlank @Size(max = 200) String description,
        @Size(max = 255) String notes) {

    public ParcelOrder toOrder() {
        return new ParcelOrder(senderName.trim(), senderPhone, receiverName.trim(), receiverPhone, size, weightKg,
                description.trim(), notes);
    }
}
