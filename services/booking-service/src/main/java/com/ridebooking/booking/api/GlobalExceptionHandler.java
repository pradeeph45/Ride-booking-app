package com.ridebooking.booking.api;

import com.ridebooking.booking.application.IdempotencyKeyReusedException;
import com.ridebooking.booking.domain.AlreadyRatedException;
import com.ridebooking.booking.domain.BookingAccessDeniedException;
import com.ridebooking.booking.domain.BookingNotFoundException;
import com.ridebooking.booking.domain.InvalidBookingTransitionException;
import com.ridebooking.booking.domain.OfferNotActiveException;
import com.ridebooking.booking.domain.OfferNotFoundException;
import com.ridebooking.booking.domain.RatingNotAllowedException;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ApiError> validation(MethodArgumentNotValidException e) {
        Map<String, String> fields = new LinkedHashMap<>();
        e.getBindingResult().getFieldErrors().forEach(f -> fields.putIfAbsent(f.getField(), f.getDefaultMessage()));
        return ResponseEntity.badRequest().body(ApiError.of("VALIDATION_FAILED", "Request validation failed", fields));
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class})
    ResponseEntity<ApiError> malformed() {
        return ResponseEntity.badRequest().body(ApiError.of("MALFORMED_REQUEST", "Malformed request"));
    }

    /** Messages come from our own code (bad coordinates, trip too short, bad cursor), so they are safe to show. */
    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<ApiError> invalid(IllegalArgumentException e) {
        return ResponseEntity.badRequest().body(ApiError.of("INVALID_REQUEST", e.getMessage()));
    }

    @ExceptionHandler(BookingNotFoundException.class)
    ResponseEntity<ApiError> notFound(BookingNotFoundException e) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(ApiError.of("BOOKING_NOT_FOUND", e.getMessage()));
    }

    @ExceptionHandler(BookingAccessDeniedException.class)
    ResponseEntity<ApiError> denied(BookingAccessDeniedException e) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(ApiError.of("ACCESS_DENIED", e.getMessage()));
    }

    /** The action is not legal in the booking's current state (already accepted, already cancelled...). */
    @ExceptionHandler(InvalidBookingTransitionException.class)
    ResponseEntity<ApiError> badState(InvalidBookingTransitionException e) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiError.of("INVALID_STATE", e.getMessage()));
    }

    /**
     * Someone else changed the same booking at the same instant (e.g. two drivers accepting): version
     * conflict, lock timeout or a database deadlock victim. All are "try again" situations, never a 500.
     */
    @ExceptionHandler(ConcurrencyFailureException.class)
    ResponseEntity<ApiError> conflict() {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(ApiError.of("BOOKING_CONFLICT", "The booking was just changed by someone else. Please refresh."));
    }

    /** Same Idempotency-Key, different request: refuse rather than guess which one the client meant. */
    @ExceptionHandler(OfferNotFoundException.class)
    ResponseEntity<ApiError> offerNotFound(OfferNotFoundException e) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(ApiError.of("OFFER_NOT_FOUND", e.getMessage()));
    }

    /** The offer ran out of time, was declined, or the ride was cancelled: the driver must wait for the next one. */
    @ExceptionHandler(OfferNotActiveException.class)
    ResponseEntity<ApiError> offerNotActive(OfferNotActiveException e) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiError.of(e.isExpired() ? "OFFER_EXPIRED" : "OFFER_NOT_ACTIVE", e.getMessage()));
    }

    /** Ratings open only after the trip is completed. */
    @ExceptionHandler(RatingNotAllowedException.class)
    ResponseEntity<ApiError> ratingNotAllowed(RatingNotAllowedException e) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiError.of("TRIP_NOT_COMPLETED", e.getMessage()));
    }

    @ExceptionHandler(com.ridebooking.booking.domain.NotificationNotFoundException.class)
    ResponseEntity<ApiError> notificationNotFound(com.ridebooking.booking.domain.NotificationNotFoundException e) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(ApiError.of("NOTIFICATION_NOT_FOUND", e.getMessage()));
    }

    /** Payment opens only after the trip is completed. */
    @ExceptionHandler(com.ridebooking.booking.domain.PaymentNotAllowedException.class)
    ResponseEntity<ApiError> paymentNotAllowed(com.ridebooking.booking.domain.PaymentNotAllowedException e) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiError.of("TRIP_NOT_COMPLETED", e.getMessage()));
    }

    /** Only a scheduled ride that has no driver yet can be moved. */
    @ExceptionHandler(com.ridebooking.booking.domain.RescheduleNotAllowedException.class)
    ResponseEntity<ApiError> rescheduleNotAllowed(com.ridebooking.booking.domain.RescheduleNotAllowedException e) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiError.of("RESCHEDULE_NOT_ALLOWED", e.getMessage()));
    }

    /** Nothing to cash out, or less than the minimum. */
    @ExceptionHandler(com.ridebooking.booking.application.PayoutNotAllowedException.class)
    ResponseEntity<ApiError> payoutNotAllowed(com.ridebooking.booking.application.PayoutNotAllowedException e) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiError.of("PAYOUT_NOT_ALLOWED", e.getMessage()));
    }

    /** The price went up since the rider looked: they must confirm the new one. */
    @ExceptionHandler(com.ridebooking.booking.application.FareChangedException.class)
    ResponseEntity<ApiError> fareChanged(com.ridebooking.booking.application.FareChangedException e) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiError.of("FARE_CHANGED", e.getMessage()));
    }

    /** The driver can no longer take this shared rider. */
    @ExceptionHandler(com.ridebooking.booking.domain.PoolNotAvailableException.class)
    ResponseEntity<ApiError> poolNotAvailable(com.ridebooking.booking.domain.PoolNotAvailableException e) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiError.of("POOL_NOT_AVAILABLE", e.getMessage()));
    }

    /** A wrong delivery code: the driver may try again until the limit. */
    @ExceptionHandler(com.ridebooking.booking.domain.WrongDeliveryCodeException.class)
    ResponseEntity<ApiError> wrongDeliveryCode(com.ridebooking.booking.domain.WrongDeliveryCodeException e) {
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY).body(ApiError.of("WRONG_DELIVERY_CODE", e.getMessage()));
    }

    @ExceptionHandler(com.ridebooking.booking.domain.DeliveryCodeLockedException.class)
    ResponseEntity<ApiError> deliveryCodeLocked(com.ridebooking.booking.domain.DeliveryCodeLockedException e) {
        return ResponseEntity.status(HttpStatus.LOCKED).body(ApiError.of("DELIVERY_CODE_LOCKED", e.getMessage()));
    }

    /** The rider has not yet had the full waiting time. */
    @ExceptionHandler(com.ridebooking.booking.domain.NoShowNotAllowedException.class)
    ResponseEntity<ApiError> noShowTooEarly(com.ridebooking.booking.domain.NoShowNotAllowedException e) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiError.of("NO_SHOW_TOO_EARLY", e.getMessage()));
    }

    @ExceptionHandler(com.ridebooking.booking.domain.RefundNotAllowedException.class)
    ResponseEntity<ApiError> refundNotAllowed(com.ridebooking.booking.domain.RefundNotAllowedException e) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiError.of("REFUND_NOT_ALLOWED", e.getMessage()));
    }

    /** A rating is final: a second, different answer for the same trip is refused. */
    @ExceptionHandler(AlreadyRatedException.class)
    ResponseEntity<ApiError> alreadyRated(AlreadyRatedException e) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiError.of("ALREADY_RATED", e.getMessage()));
    }

    @ExceptionHandler(IdempotencyKeyReusedException.class)
    ResponseEntity<ApiError> keyReused(IdempotencyKeyReusedException e) {
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY).body(ApiError.of("IDEMPOTENCY_KEY_REUSED", e.getMessage()));
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ApiError> unexpected(Exception e) {
        if (e instanceof ErrorResponse spring) { // framework errors keep their own status: 404 unknown URL, 405 wrong method...
            return ResponseEntity.status(spring.getStatusCode()).body(ApiError.of("HTTP_" + spring.getStatusCode().value(), "Request failed"));
        }
        log.error("Unhandled exception", e);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(ApiError.of("INTERNAL_ERROR", "Unexpected error"));
    }
}
