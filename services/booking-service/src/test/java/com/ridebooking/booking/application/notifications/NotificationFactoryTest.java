package com.ridebooking.booking.application.notifications;

import static org.assertj.core.api.Assertions.assertThat;

import com.ridebooking.booking.application.notifications.BookingEvent.Type;
import com.ridebooking.booking.application.notifications.NotificationFactory.Draft;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Who is told what, and the wire format of an event. */
class NotificationFactoryTest {

    final UUID rider = UUID.randomUUID();
    final UUID driver = UUID.randomUUID();
    final UUID booking = UUID.randomUUID();

    private BookingEvent event(Type type, UUID driverId, String amount, String invoice) {
        return new BookingEvent(UUID.randomUUID(), type, booking, rider, driverId,
                amount == null ? null : new BigDecimal(amount), "INR", invoice, Instant.ofEpochMilli(1_800_000_000_000L));
    }

    private List<Draft> drafts(Type type, UUID driverId, String amount, String invoice) {
        return NotificationFactory.draftsFor(event(type, driverId, amount, invoice));
    }

    @Test
    void theRiderHearsAboutTheirDriversProgress() {
        for (Type t : List.of(Type.RIDE_MATCHED, Type.DRIVER_ARRIVED, Type.TRIP_STARTED)) {
            List<Draft> d = drafts(t, driver, null, null);

            assertThat(d).hasSize(1);
            assertThat(d.get(0).userId()).isEqualTo(rider);
            assertThat(d.get(0).audience()).isEqualTo("RIDER");
        }
    }

    @Test
    void bothSidesHearWhenATripCompletes() {
        List<Draft> d = drafts(Type.TRIP_COMPLETED, driver, "152.9", null);

        assertThat(d).extracting(Draft::userId).containsExactlyInAnyOrder(rider, driver);
        assertThat(d).extracting(Draft::body).allMatch(b -> b.contains("₹152.90"));
        assertThat(d.stream().filter(x -> x.userId().equals(driver)).findFirst().orElseThrow().audience()).isEqualTo("DRIVER");
    }

    @Test
    void aCancelledRideTellsTheDriverButNotTheRiderWhoDidIt() {
        List<Draft> d = drafts(Type.RIDE_CANCELLED, driver, null, null);

        assertThat(d).singleElement().satisfies(x -> {
            assertThat(x.userId()).isEqualTo(driver);
            assertThat(x.audience()).isEqualTo("DRIVER");
        });
    }

    @Test
    void aRideCancelledBeforeAnyDriverWasAssignedTellsNobody() {
        assertThat(drafts(Type.RIDE_CANCELLED, null, null, null)).isEmpty();
    }

    @Test
    void anExpiredRideTellsTheRider() {
        assertThat(drafts(Type.RIDE_EXPIRED, null, null, null)).singleElement()
                .satisfies(x -> assertThat(x.userId()).isEqualTo(rider));
    }

    @Test
    void paymentMessagesNameTheAmountAndTheInvoice() {
        assertThat(drafts(Type.PAYMENT_SUCCEEDED, driver, "120", "INV-000007").get(0).body())
                .isEqualTo("₹120.00 paid. Invoice INV-000007 is ready.");
        assertThat(drafts(Type.PAYMENT_FAILED, driver, "120", null).get(0).body()).contains("₹120.00").contains("try again");
    }

    @Test
    void anEventSurvivesTheTripThroughJson() {
        BookingEvent original = event(Type.PAYMENT_SUCCEEDED, driver, "152.90", "INV-000001");

        // 152.90 and 152.9 are the same amount even though BigDecimal.equals tells them apart
        assertThat(BookingEvent.parse(original.toJson()).orElseThrow()).usingRecursiveComparison()
                .withComparatorForType(BigDecimal::compareTo, BigDecimal.class).isEqualTo(original);
    }

    @Test
    void optionalFieldsMayBeAbsent() {
        BookingEvent original = event(Type.RIDE_EXPIRED, null, null, null);

        assertThat(BookingEvent.parse(original.toJson())).contains(original);
    }

    @Test
    void theEventCarriesNothingPersonal() {
        String json = event(Type.TRIP_COMPLETED, driver, "99", null).toJson();

        assertThat(json).doesNotContain("address").doesNotContain("email").doesNotContain("name").doesNotContain("phone");
    }

    @Test
    void garbageIsRefusedNotThrown() {
        assertThat(BookingEvent.parse("not json")).isEmpty();
        assertThat(BookingEvent.parse("{}")).isEmpty();
        assertThat(BookingEvent.parse("{\"eventId\":\"x\",\"type\":\"NOPE\",\"bookingId\":\"y\",\"riderId\":\"z\",\"occurredAt\":1}")).isEmpty();
    }

    @Test
    void valuesWithUnexpectedCharactersAreNeverWrittenIntoAnEvent() {
        BookingEvent bad = new BookingEvent(UUID.randomUUID(), Type.PAYMENT_SUCCEEDED, booking, rider, driver,
                BigDecimal.ONE, "INR", "INV\",\"x\":\"y", Instant.now());

        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class, bad::toJson);
    }

    @Test
    void whenTheDriverCancelsTheRiderIsToldTheyWillNotBeChargedAndNoOneElseIsNotified() {
        List<Draft> drafts = drafts(Type.DRIVER_CANCELLED, null, null, null);

        assertThat(drafts).singleElement().satisfies(d -> {
            assertThat(d.userId()).isEqualTo(rider);
            assertThat(d.audience()).isEqualTo("RIDER");
            assertThat(d.body()).containsIgnoringCase("no charge");
        });
    }

    @Test
    void aNoShowTellsTheRider() {
        List<Draft> drafts = drafts(Type.RIDE_NO_SHOW, driver, null, null);

        assertThat(drafts).singleElement().satisfies(d -> assertThat(d.userId()).isEqualTo(rider));
    }
}
