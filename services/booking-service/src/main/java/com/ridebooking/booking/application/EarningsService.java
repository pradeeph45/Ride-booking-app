package com.ridebooking.booking.application;

import com.ridebooking.booking.domain.Booking;
import com.ridebooking.booking.domain.BookingRepository;
import com.ridebooking.booking.domain.BookingStatus;
import com.ridebooking.booking.domain.DriverPayout;
import com.ridebooking.booking.domain.DriverPayoutRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * What a driver has earned and how they cash out. Earnings are the fare of completed trips less the platform
 * commission. A trip is paid out at most once: the payout id on the trip is set while the trips are row-locked.
 * Dates are UTC days. All trips are assumed to be in one currency (INR today).
 */
@Service
public class EarningsService {

    public static final int MAX_DAYS = 90;

    /** Totals for a set of trips. */
    public record Totals(int trips, BigDecimal gross, BigDecimal commission, BigDecimal net) {
        static final Totals NONE = new Totals(0, BigDecimal.ZERO.setScale(2), BigDecimal.ZERO.setScale(2), BigDecimal.ZERO.setScale(2));
    }

    public record Summary(String currency, LocalDate from, LocalDate to, Totals total, Map<LocalDate, Totals> perDay, Totals unpaid) {
    }

    private final BookingRepository bookings;
    private final DriverPayoutRepository payouts;
    private final EarningsProperties props;
    private final Clock clock;

    public EarningsService(BookingRepository bookings, DriverPayoutRepository payouts, EarningsProperties props, Clock clock) {
        this.bookings = bookings;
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

        Map<LocalDate, List<Booking>> byDay = new TreeMap<>();
        for (int i = 0; i < days; i++) {
            byDay.put(first.plusDays(i), new ArrayList<>());
        }
        List<Booking> inPeriod = bookings.findByDriverIdAndStatusAndCompletedAtGreaterThanEqualAndCompletedAtLessThan(
                driverId, BookingStatus.COMPLETED, from, to).stream().filter(b -> b.getFinalFare() != null).toList();
        inPeriod.forEach(b -> byDay.get(LocalDate.ofInstant(b.getCompletedAt(), ZoneOffset.UTC)).add(b));

        Map<LocalDate, Totals> perDay = new TreeMap<>();
        byDay.forEach((d, list) -> perDay.put(d, totalsOf(list)));

        List<Booking> unpaid = bookings.findByDriverIdAndStatusAndCompletedAtGreaterThanEqualAndCompletedAtLessThan(
                driverId, BookingStatus.COMPLETED, Instant.EPOCH, to).stream()
                .filter(b -> b.getPayoutId() == null && b.getFinalFare() != null).toList();
        String currency = !inPeriod.isEmpty() ? inPeriod.get(0).getCurrency() : unpaid.isEmpty() ? "INR" : unpaid.get(0).getCurrency();
        return new Summary(currency, first, today, totalsOf(inPeriod), perDay, totalsOf(unpaid));
    }

    /** Cashes out every completed trip not yet paid. Repeating it right away finds nothing left and is refused. */
    @Transactional
    public DriverPayout requestPayout(UUID driverId) {
        List<Booking> unpaid = bookings.lockUnpaidTrips(driverId);
        if (unpaid.isEmpty()) {
            throw new PayoutNotAllowedException("There are no earnings to pay out.");
        }
        Totals t = totalsOf(unpaid);
        if (t.net().compareTo(props.minPayout()) < 0) {
            throw new PayoutNotAllowedException("The smallest payout is " + props.minPayout().toPlainString()
                    + "; you have " + t.net().toPlainString() + " so far.");
        }
        DriverPayout payout = payouts.saveAndFlush(new DriverPayout(driverId, t.trips(), t.gross(), t.commission(), t.net(),
                unpaid.get(0).getCurrency(), clock.instant()));
        bookings.attachToPayout(payout.getId(), unpaid.stream().map(Booking::getId).toList());
        return payout;
    }

    @Transactional(readOnly = true)
    public List<DriverPayout> payoutsOf(UUID driverId) {
        return payouts.findTop50ByDriverIdOrderByRequestedAtDesc(driverId);
    }

    /** Commission is rounded once on the total, so day figures can differ from the sum by a cent; the total is the truth. */
    private Totals totalsOf(List<Booking> trips) {
        if (trips.isEmpty()) {
            return Totals.NONE;
        }
        BigDecimal gross = trips.stream().map(Booking::getFinalFare).reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);
        BigDecimal commission = gross.multiply(props.commissionRate()).setScale(2, RoundingMode.HALF_UP);
        return new Totals(trips.size(), gross, commission, gross.subtract(commission));
    }
}
