package com.ridebooking.booking.application.notifications;

import static org.assertj.core.api.Assertions.assertThat;

import com.ridebooking.booking.domain.BookingStatus;
import com.ridebooking.booking.domain.ParcelDetails;
import com.ridebooking.booking.domain.ParcelSize;
import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ReceiverNoticesTest {

    private final ParcelDetails p = ParcelDetails.create(UUID.randomUUID(), "Asha", "+919800000001", "Ravi", "+919800000002",
            ParcelSize.SMALL, new BigDecimal("1.5"), "Documents", null);

    @Test
    void theReceiverGetsTheCodeOnlyWhileTheParcelIsOnItsWay() {
        assertThat(ReceiverNotices.messageFor(BookingStatus.STARTED, p)).hasValueSatisfying(m ->
                assertThat(m).contains("Ravi").contains("Asha").contains(p.getDeliveryCode()).contains("in your hands"));
        assertThat(ReceiverNotices.messageFor(BookingStatus.COMPLETED, p)).hasValueSatisfying(m ->
                assertThat(m).contains("delivered").doesNotContain(p.getDeliveryCode()));
    }

    @Test
    void everyOtherStepIsSilent() {
        for (BookingStatus s : new BookingStatus[]{BookingStatus.REQUESTED, BookingStatus.MATCHED, BookingStatus.ARRIVED,
                BookingStatus.CANCELLED, BookingStatus.EXPIRED, BookingStatus.NO_SHOW}) {
            assertThat(ReceiverNotices.messageFor(s, p)).as(s.name()).isEmpty();
        }
    }
}
