package com.ridebooking.booking.application;

import com.ridebooking.booking.domain.Booking;
import com.ridebooking.booking.domain.BookingRepository;
import com.ridebooking.booking.domain.BookingStatus;
import com.ridebooking.booking.domain.DriverPayout;
import com.ridebooking.booking.domain.DriverPayoutRepository;
import com.ridebooking.booking.domain.Payment;
import com.ridebooking.booking.domain.PaymentKind;
import com.ridebooking.booking.domain.PaymentRepository;
import com.ridebooking.booking.domain.PaymentStatus;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * What a driver has earned and how they cash out. A trip earns money only once the rider's payment for it has
 * SUCCEEDED, and only on what was kept: the amount charged less anything refunded. A trip whose charge is pending,
 * failed or fully refunded earns nothing yet and is counted as {@code awaitingPayment}. The platform commission is
 * taken from that amount. A trip is paid out at most once: the payout id on the trip is set while the trips are
 * row-locked. Dates are UTC days. All trips are assumed to be in one currency (INR today).
 *
 * <p>A refund made after a payout is not clawed back here; that is a separate decision for whoever runs payouts.
 */
@Service
public class EarningsService {

    public static final int MAX_DAYS = 90;

    /** Totals for a set of trips. */
    public record Totals(int trips, BigDecimal gross, BigDecimal commission, BigDecimal net) {
        static final Totals NONE = new Totals(0, BigDecimal.ZERO.setScale(2), BigDecimal.ZERO.setScale(2), BigDecimal.ZERO.setScale(2));
    }

    /** A trip together with what the driver earns on it (the amount collected and kept). */
    private record Earned(Booking trip, BigDecimal amount) {
    }

    public record Summary(String currency, LocalDate from, LocalDate to, Totals total, Map<LocalDate, Totals> perDay,
                          Totals unpaid, int awaitingPayment) {
    }

    private final BookingRepository bookings;
    private final PaymentRepository payments;
    private final DriverPayoutRepository payouts;
    private final EarningsProperties props;
    private final Clock clock;

    public EarningsService(BookingRepository bookings, PaymentRepository payments, DriverPayoutRepository payouts,
                           EarningsProperties props, Clock clock) {
        this.bookings = bookings;
        this.payments = payments;
        this.payouts = payouts;
        this.props = props;
        this.clock = clock;
    }

    /** The last {@code days} days (today included) of a driver's earnings, plus everything not yet paid out. */
    @Transactional(readOnly = true)
    public Summary summary(UUID driverId, int days) {
        if (days < 1 || days > MAX_DAYS) {
            throw new IllegalArgumentException("days must be between 1 and " + MAX_DAYS);
        }
        LocalDate today = LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);
        LocalDate first = today.minusDays(days - 1L);
        Instant from = first.atStartOfDay().toInstant(ZoneOffset.UTC);
        Instant to = today.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC);

        Map<LocalDate, List<Earned>> byDay = new TreeMap<>();
        for (int i = 0; i < days; i++) {
            byDay.put(first.plusDays(i), new ArrayList<>());
        }
        List<Earned> inPeriod = earned(bookings.findByDriverIdAndStatusAndCompletedAtGreaterThanEqualAndCompletedAtLessThan(
                driverId, BookingStatus.COMPLETED, from, to));
        inPeriod.forEach(e -> byDay.get(LocalDate.ofInstant(e.trip().getCompletedAt(), ZoneOffset.UTC)).add(e));
        Map<LocalDate, Totals> perDay = new TreeMap<>();
        byDay.forEach((d, list) -> perDay.put(d, totalsOf(list)));

        List<Booking> notPaidOut = bookings.findByDriverIdAndStatusAndPayoutIdIsNull(driverId, BookingStatus.COMPLETED);
        List<Earned> unpaid = earned(notPaidOut);
        String currency = !inPeriod.isEmpty() ? inPeriod.get(0).trip().getCurrency()
                : unpaid.isEmpty() ? "INR" : unpaid.get(0).trip().getCurrency();
        return new Summary(currency, first, today, totalsOf(inPeriod), perDay, totalsOf(unpaid), notPaidOut.size() - unpaid.size());
    }

    /** Cashes out every collected, unpaid trip. Repeating it right away finds nothing left and is refused. */
    @Transactional
    public DriverPayout requestPayout(UUID driverId) {
        List<Earned> unpaid = earned(bookings.lockUnpaidTrips(driverId));
        if (unpaid.isEmpty()) {
            throw new PayoutNotAllowedException("There are no collected earnings to pay out.");
        }
        Totals t = totalsOf(unpaid);
        if (t.net().compareTo(props.minPayout()) < 0) {
            throw new PayoutNotAllowedException("The smallest payout is " + props.minPayout().toPlainString()
                    + "; you have " + t.net().toPlainString() + " so far.");
        }
        DriverPayout payout = payouts.saveAndFlush(new DriverPayout(driverId, t.trips(), t.gross(), t.commission(), t.net(),
                unpaid.get(0).trip().getCurrency(), clock.instant()));
        bookings.attachToPayout(payout.getId(), unpaid.stream().map(e -> e.trip().getId()).toList());
        return payout;
    }

    @Transactional(readOnly = true)
    public List<DriverPayout> payoutsOf(UUID driverId) {
        return payouts.findTop50ByDriverIdOrderByRequestedAtDesc(driverId);
    }

    /** Keeps only the trips whose fare was really collected, each with the amount kept (charged less refunded). */
    private List<Earned> earned(List<Booking> trips) {
        if (trips.isEmpty()) {
            return List.of();
        }
        Map<UUID, Payment> byTrip = new HashMap<>();
        payments.findByBookingIdIn(trips.stream().map(Booking::getId).toList()).forEach(p -> byTrip.put(p.getBookingId(), p));
        List<Earned> out = new ArrayList<>();
        for (Booking trip : trips) {
            Payment p = byTrip.get(trip.getId());
            if (p == null || p.getStatus() != PaymentStatus.SUCCEEDED || p.getKind() != PaymentKind.TRIP_FARE) {
                continue;
            }
            BigDecimal kept = p.getAmount().subtract(p.getRefundedAmount());
            if (kept.signum() > 0) {
                out.add(new Earned(trip, kept));
            }
        }
        return out;
    }

    /** Commission is rounded once on the total, so day figures can differ from the sum by a cent; the total is the truth. */
    private Totals totalsOf(List<Earned> trips) {
        if (trips.isEmpty()) {
            return Totals.NONE;
        }
        BigDecimal gross = trips.stream().map(Earned::amount).reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);
        BigDecimal commission = gross.multiply(props.commissionRate()).setScale(2, RoundingMode.HALF_UP);
        return new Totals(trips.size(), gross, commission, gross.subtract(commission));
    }
}
