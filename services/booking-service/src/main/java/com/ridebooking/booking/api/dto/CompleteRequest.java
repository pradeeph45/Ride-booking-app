package com.ridebooking.booking.api.dto;

import jakarta.validation.constraints.Pattern;

/** Body of "complete trip". Only a parcel delivery needs it: the code the receiver gave the driver. */
public record CompleteRequest(@Pattern(regexp = "^[0-9]{4}$", message = "must be 4 digits") String deliveryCode) {}
