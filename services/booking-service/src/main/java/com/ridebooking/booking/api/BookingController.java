package com.ridebooking.booking.api;

import com.ridebooking.booking.api.dto.BookingPageResponse;
import com.ridebooking.booking.api.dto.BookingResponse;
import com.ridebooking.booking.api.dto.CompleteRequest;
import com.ridebooking.booking.api.dto.CreateBookingRequest;
import com.ridebooking.booking.api.dto.FareEstimateRequest;
import com.ridebooking.booking.api.dto.RescheduleRequest;
import com.ridebooking.booking.api.dto.FareQuoteResponse;
import com.ridebooking.booking.application.BookingPage;
import com.ridebooking.booking.application.BookingService;
import com.ridebooking.booking.application.CreateResult;
import com.ridebooking.booking.application.CurrentUser;
import com.ridebooking.booking.application.NewBooking;
import com.ridebooking.booking.domain.BookingStatus;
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
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Role rules (RIDER vs DRIVER) are enforced centrally in SecurityConfig; ownership rules (is this MY
 * booking?) are enforced in BookingService, using the identity from the verified token only.
 */
@RestController
@RequestMapping("/bookings")
public class BookingController {

    private final BookingService service;
    private final BookingViews views;

    public BookingController(BookingService service, BookingViews views) {
        this.service = service;
        this.views = views;
    }

    // ---- rider ---------------------------------------------------------------------------------

    @PostMapping("/estimate")
    public List<FareQuoteResponse> estimate(@Valid @RequestBody FareEstimateRequest request) {
        return service.estimate(request.pickup().toDomain(), request.drop().toDomain(), request.parcelSize(),
                        Boolean.TRUE.equals(request.pool()))
                .stream().map(FareQuoteResponse::from).toList();
    }

    /**
     * Books a ride. Send an Idempotency-Key header (a random UUID per user action) to make retries safe:
     * the first call answers 201 Created; a retry with the same key answers 200 OK with the SAME booking and
     * an Idempotent-Replayed: true header, and never creates a second one.
     */
    @PostMapping
    public ResponseEntity<BookingResponse> create(@AuthenticationPrincipal Jwt jwt,
                                                  @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                                                  @Valid @RequestBody CreateBookingRequest request) {
        CreateResult result = service.create(CurrentUser.from(jwt), new NewBooking(request.serviceType(),
                request.pickup().toDomain(), request.drop().toDomain(), idempotencyKey, request.scheduledFor(),
                request.parcel() == null ? null : request.parcel().toOrder(), Boolean.TRUE.equals(request.pool()),
                request.expectedFare()));
        BookingResponse body = views.of(CurrentUser.from(jwt).id(), result.booking());
        return result.replayed()
                ? ResponseEntity.ok().header("Idempotent-Replayed", "true").body(body)
                : ResponseEntity.status(HttpStatus.CREATED).body(body);
    }

    /** Moves a scheduled ride to a new pickup time (only while no driver has it). */
    @PostMapping("/{id}/reschedule")
    public BookingResponse reschedule(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
                                      @Valid @RequestBody RescheduleRequest request) {
        return views.of(CurrentUser.from(jwt).id(), service.reschedule(id, CurrentUser.from(jwt), request.scheduledFor()));
    }

    @PostMapping("/{id}/cancel")
    public BookingResponse cancel(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return views.of(CurrentUser.from(jwt).id(), service.cancel(id, CurrentUser.from(jwt)));
    }

    /** What cancelling would cost right now (0 = free), so the app can warn the rider before they confirm. */
    @GetMapping("/{id}/cancellation-fee")
    public java.util.Map<String, Object> cancellationFee(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        java.math.BigDecimal fee = service.cancellationFeeQuote(id, CurrentUser.from(jwt));
        return java.util.Map.of("fee", fee, "free", fee.signum() == 0);
    }

    // ---- both ----------------------------------------------------------------------------------

    @GetMapping("/{id}")
    public BookingResponse get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return views.of(CurrentUser.from(jwt).id(), service.get(id, CurrentUser.from(jwt)));
    }

    /** Ride history: the caller's own bookings, newest first. Page with ?cursor= (from the previous page). */
    @GetMapping
    public BookingPageResponse history(@AuthenticationPrincipal Jwt jwt,
                                       @RequestParam(required = false) BookingStatus status,
                                       @RequestParam(required = false) String cursor,
                                       @RequestParam(defaultValue = "20") int limit) {
        BookingPage page = service.history(CurrentUser.from(jwt), status, cursor, limit);
        return new BookingPageResponse(views.list(CurrentUser.from(jwt).id(), page.items()), page.nextCursor());
    }

    // ---- driver: the trip steps. Taking a ride happens through an OFFER (see OfferController). ----------

    @PostMapping("/{id}/arrive")
    public BookingResponse arrive(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return views.of(CurrentUser.from(jwt).id(), service.arrive(id, CurrentUser.from(jwt)));
    }

    /** The driver gives the ride up before the trip starts: it goes back to matching and the rider is not charged. */
    @PostMapping("/{id}/driver-cancel")
    public BookingResponse driverCancel(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return views.of(CurrentUser.from(jwt).id(), service.driverCancel(id, CurrentUser.from(jwt)));
    }

    /** The driver waited at the pickup and the rider never came (only after the configured waiting time). */
    @PostMapping("/{id}/no-show")
    public BookingResponse noShow(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return views.of(CurrentUser.from(jwt).id(), service.noShow(id, CurrentUser.from(jwt)));
    }

    @PostMapping("/{id}/start")
    public BookingResponse start(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return views.of(CurrentUser.from(jwt).id(), service.start(id, CurrentUser.from(jwt)));
    }

    @PostMapping("/{id}/complete")
    public BookingResponse complete(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
                                    @Valid @org.springframework.web.bind.annotation.RequestBody(required = false) CompleteRequest body) {
        return views.of(CurrentUser.from(jwt).id(),
                service.complete(id, CurrentUser.from(jwt), body == null ? null : body.deliveryCode()));
    }
}
