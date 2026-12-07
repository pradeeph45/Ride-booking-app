package com.ridebooking.booking.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.ridebooking.booking.api.dto.ParcelResponse;
import com.ridebooking.booking.application.BookingService;
import com.ridebooking.booking.application.DeliveryCodeGuard;
import com.ridebooking.booking.application.FareCalculator;
import com.ridebooking.booking.application.FareQuote;
import com.ridebooking.booking.application.ParcelOrder;
import com.ridebooking.booking.application.ParcelProperties;
import com.ridebooking.booking.application.ScheduleProperties;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;

class ParcelDeliveryTest {

    static final Place A = Place.of(12.9756, 77.6050, "A");
    static final Place B = Place.of(12.9352, 77.6245, "B");
    static final ParcelProperties RULES = new ParcelProperties(new BigDecimal("1.00"), new BigDecimal("1.25"), new BigDecimal("1.60"), 3);

    private ParcelDetails parcel(UUID bookingId) {
        return ParcelDetails.create(bookingId, "Asha", "+919800000001", "Ravi", "+919800000002",
                ParcelSize.SMALL, new BigDecimal("1.5"), "Documents", null);
    }

    // ---- the code itself

    @Test
    void deliveryCodeIsFourDigitsAndOnlyTheRightOneMatches() {
        ParcelDetails p = parcel(UUID.randomUUID());

        assertThat(p.getDeliveryCode()).matches("^[0-9]{4}$");
        assertThat(p.codeMatches(p.getDeliveryCode())).isTrue();
        assertThat(p.codeMatches(" " + p.getDeliveryCode() + " ")).isTrue(); // stray spaces from typing are forgiven
        String other = p.getDeliveryCode().equals("0000") ? "0001" : "0000";
        assertThat(p.codeMatches(other)).isFalse();
        assertThat(p.codeMatches(null)).isFalse();
    }

    // ---- who may see what

    @Test
    void onlyTheRiderSeesTheCodeAndOnlyTheTwoPartiesSeeContacts() {
        UUID rider = UUID.randomUUID(), driver = UUID.randomUUID(), stranger = UUID.randomUUID();
        ParcelDetails p = parcel(UUID.randomUUID());

        ParcelResponse forRider = ParcelResponse.from(p, rider, rider, driver);
        ParcelResponse forDriver = ParcelResponse.from(p, driver, rider, driver);
        ParcelResponse forStranger = ParcelResponse.from(p, stranger, rider, driver);

        assertThat(forRider.deliveryCode()).isEqualTo(p.getDeliveryCode());
        assertThat(forRider.receiverPhone()).isEqualTo("+919800000002");
        assertThat(forDriver.deliveryCode()).isNull(); // the driver must be TOLD the code by the receiver
        assertThat(forDriver.receiverPhone()).isEqualTo("+919800000002");
        assertThat(forStranger.deliveryCode()).isNull();
        assertThat(forStranger.receiverPhone()).isNull();
        assertThat(forStranger.senderName()).isNull();
        assertThat(forStranger.description()).isEqualTo("Documents"); // what is being carried is not secret
    }

    // ---- size, weight and vehicle

    @Test
    void largeParcelsDoNotFitOnABikeAndPremiumCarsCarryNoParcels() {
        assertThat(ParcelSize.LARGE.fitsOn(ServiceType.BIKE)).isFalse();
        assertThat(ParcelSize.MEDIUM.fitsOn(ServiceType.BIKE)).isTrue();
        assertThat(ParcelSize.LARGE.fitsOn(ServiceType.AUTO)).isTrue();
        assertThat(ParcelSize.SMALL.fitsOn(ServiceType.CAR_SEDAN)).isFalse();
        assertThat(ParcelSize.SMALL.fitsOn(ServiceType.CAR_SUV)).isFalse();
    }

    @Test
    void orderRejectsATooHeavyParcelAndAnUnsuitableVehicle() {
        ParcelOrder heavy = new ParcelOrder("A", "+911234567", "B", "+917654321", ParcelSize.SMALL, new BigDecimal("6"), "Books", null);
        ParcelOrder large = new ParcelOrder("A", "+911234567", "B", "+917654321", ParcelSize.LARGE, new BigDecimal("20"), "Chair", null);

        assertThatThrownBy(() -> heavy.validateFor(ServiceType.BIKE)).hasMessageContaining("at most 5 kg");
        assertThatThrownBy(() -> large.validateFor(ServiceType.BIKE)).hasMessageContaining("cannot be sent by bike");
        large.validateFor(ServiceType.CAR_MINI); // fine
    }

    // ---- price

    @Test
    void parcelFareIsTheRideFareTimesTheSizeMultiplier() {
        BookingService service = new BookingService(null, null, new FareCalculator(), Clock.fixed(Instant.EPOCH, ZoneOffset.UTC),
                null, null, null, null, null, null, null, null, null,
                new ScheduleProperties(Duration.ofMinutes(15), Duration.ofDays(30), Duration.ofMinutes(10),
                        Duration.ofMinutes(5), Duration.ofMinutes(5)), RULES, null, null,
                new com.ridebooking.booking.application.PoolProperties(new BigDecimal("0.70"), 3, 1.0, 1.5), null,
                new com.ridebooking.booking.application.surge.SurgeService(
                        new com.ridebooking.booking.application.surge.SurgeProperties(false, 3, 5, Duration.ofMinutes(10),
                                Duration.ofSeconds(30), 1.5, new BigDecimal("1.20"), 2.5, new BigDecimal("1.50"), 4, new BigDecimal("2.00"),
                                new BigDecimal("2.00"), 3),
                        null, null, Clock.systemUTC(), null)); // surge off: it never touches the repository or the directory

        FareQuote ride = service.estimate(A, B).stream().filter(q -> q.serviceType() == ServiceType.AUTO).findFirst().orElseThrow();
        List<FareQuote> medium = service.estimate(A, B, ParcelSize.MEDIUM);
        FareQuote parcelAuto = medium.stream().filter(q -> q.serviceType() == ServiceType.AUTO).findFirst().orElseThrow();

        assertThat(parcelAuto.fare()).isEqualByComparingTo(ride.fare().multiply(new BigDecimal("1.25")).setScale(2, java.math.RoundingMode.HALF_UP));
        assertThat(medium).extracting(FareQuote::serviceType).containsExactly(ServiceType.BIKE, ServiceType.AUTO, ServiceType.CAR_MINI);
        assertThat(service.estimate(A, B, ParcelSize.LARGE)).extracting(FareQuote::serviceType)
                .containsExactly(ServiceType.AUTO, ServiceType.CAR_MINI); // no bike for a large parcel
    }

    // ---- the guard: wrong codes are counted and the code locks

    /** An in-memory stand-in for the repository, so the counting rules run without a database. */
    private static final class Fixture {
        final UUID bookingId = UUID.randomUUID();
        final ParcelDetails parcel;
        final int[] failures = {0};
        final DeliveryCodeGuard guard;

        Fixture() {
            parcel = ParcelDetails.create(bookingId, "Asha", "+919800000001", "Ravi", "+919800000002",
                    ParcelSize.SMALL, new BigDecimal("1"), "Keys", null);
            ParcelDetailsRepository repo = mock(ParcelDetailsRepository.class);
            when(repo.findById(bookingId)).thenReturn(Optional.of(parcel));
            when(repo.failedAttempts(bookingId)).thenAnswer(i -> failures[0]);
            when(repo.recordFailedAttempt(bookingId)).thenAnswer(i -> ++failures[0]);
            PlatformTransactionManager tm = mock(PlatformTransactionManager.class);
            when(tm.getTransaction(any(TransactionDefinition.class))).thenReturn(new SimpleTransactionStatus());
            guard = new DeliveryCodeGuard(repo, RULES, tm);
        }

        String wrong() {
            return parcel.getDeliveryCode().equals("0000") ? "0001" : "0000";
        }
    }

    @Test
    void correctCodePassesAndIsNotCountedAsAFailure() {
        Fixture f = new Fixture();

        f.guard.verify(f.bookingId, f.parcel.getDeliveryCode());

        assertThat(f.failures[0]).isZero();
    }

    @Test
    void wrongCodesAreCountedThenTheCodeLocksEvenForTheRightCode() {
        Fixture f = new Fixture();

        assertThatThrownBy(() -> f.guard.verify(f.bookingId, f.wrong()))
                .isInstanceOfSatisfying(WrongDeliveryCodeException.class, e -> assertThat(e.attemptsLeft()).isEqualTo(2));
        assertThatThrownBy(() -> f.guard.verify(f.bookingId, f.wrong()))
                .isInstanceOfSatisfying(WrongDeliveryCodeException.class, e -> assertThat(e.attemptsLeft()).isEqualTo(1));
        assertThatThrownBy(() -> f.guard.verify(f.bookingId, f.wrong())).isInstanceOf(DeliveryCodeLockedException.class);

        // locked: even the real code no longer works, so a driver cannot brute-force and then keep going
        assertThatThrownBy(() -> f.guard.verify(f.bookingId, f.parcel.getDeliveryCode())).isInstanceOf(DeliveryCodeLockedException.class);
        assertThat(f.failures[0]).isEqualTo(3);
    }

    @Test
    void aMissingCodeIsAskedForButNotCountedAsAGuess() {
        Fixture f = new Fixture();

        assertThatThrownBy(() -> f.guard.verify(f.bookingId, " ")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> f.guard.verify(f.bookingId, null)).isInstanceOf(IllegalArgumentException.class);

        assertThat(f.failures[0]).isZero();
    }

    @SuppressWarnings("unused")
    private static final Class<?> UNUSED = SimpleTransactionStatus.class;
}
