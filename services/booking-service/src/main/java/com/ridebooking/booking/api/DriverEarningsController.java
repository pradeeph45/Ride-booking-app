package com.ridebooking.booking.api;

import com.ridebooking.booking.application.CurrentUser;
import com.ridebooking.booking.application.EarningsService;
import com.ridebooking.booking.application.EarningsService.Summary;
import com.ridebooking.booking.application.EarningsService.Totals;
import com.ridebooking.booking.domain.DriverPayout;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** The calling driver's own earnings and payouts. Role DRIVER is enforced in SecurityConfig; the driver is always the token's user. */
@RestController
@RequestMapping("/driver")
public class DriverEarningsController {

    public record PayoutResponse(UUID id, int trips, BigDecimal gross, BigDecimal commission, BigDecimal net,
                                 String currency, String status, Instant requestedAt, Instant paidAt) {
        static PayoutResponse from(DriverPayout p) {
            return new PayoutResponse(p.getId(), p.getTrips(), p.getGross(), p.getCommission(), p.getNet(),
                    p.getCurrency(), p.getStatus().name(), p.getRequestedAt(), p.getPaidAt());
        }
    }

    public record DayResponse(String date, Totals totals) {
    }

    public record EarningsResponse(String currency, String from, String to, Totals total, Totals unpaid, int awaitingPayment, List<DayResponse> days) {
        static EarningsResponse from(Summary s) {
            return new EarningsResponse(s.currency(), s.from().toString(), s.to().toString(), s.total(), s.unpaid(), s.awaitingPayment(),
                    s.perDay().entrySet().stream().map(e -> new DayResponse(e.getKey().toString(), e.getValue())).toList());
        }
    }

    private final EarningsService earnings;

    public DriverEarningsController(EarningsService earnings) {
        this.earnings = earnings;
    }

    @GetMapping("/earnings")
    public EarningsResponse earnings(@AuthenticationPrincipal Jwt jwt, @RequestParam(defaultValue = "7") int days) {
        return EarningsResponse.from(earnings.summary(CurrentUser.from(jwt).id(), days));
    }

    @GetMapping("/payouts")
    public List<PayoutResponse> payouts(@AuthenticationPrincipal Jwt jwt) {
        return earnings.payoutsOf(CurrentUser.from(jwt).id()).stream().map(PayoutResponse::from).toList();
    }

    /** Cash out everything earned so far. 409 when there is nothing, or less than the minimum. */
    @PostMapping("/payouts")
    @ResponseStatus(HttpStatus.CREATED)
    public PayoutResponse requestPayout(@AuthenticationPrincipal Jwt jwt) {
        return PayoutResponse.from(earnings.requestPayout(CurrentUser.from(jwt).id()));
    }
}
