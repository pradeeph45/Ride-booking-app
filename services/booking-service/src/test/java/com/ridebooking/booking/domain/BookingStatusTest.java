package com.ridebooking.booking.domain;

import static com.ridebooking.booking.domain.BookingStatus.ARRIVED;
import static com.ridebooking.booking.domain.BookingStatus.CANCELLED;
import static com.ridebooking.booking.domain.BookingStatus.COMPLETED;
import static com.ridebooking.booking.domain.BookingStatus.EXPIRED;
import static com.ridebooking.booking.domain.BookingStatus.MATCHED;
import static com.ridebooking.booking.domain.BookingStatus.NO_SHOW;
import static com.ridebooking.booking.domain.BookingStatus.REQUESTED;
import static com.ridebooking.booking.domain.BookingStatus.STARTED;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class BookingStatusTest {

    @Test
    void happyPathMovesForwardOneStepAtATime() {
        assertThat(REQUESTED.canMoveTo(MATCHED)).isTrue();
        assertThat(MATCHED.canMoveTo(ARRIVED)).isTrue();
        assertThat(ARRIVED.canMoveTo(STARTED)).isTrue();
        assertThat(STARTED.canMoveTo(COMPLETED)).isTrue();
    }

    @Test
    void stepsCannotBeSkippedOrReversed() {
        assertThat(REQUESTED.canMoveTo(STARTED)).isFalse();
        assertThat(MATCHED.canMoveTo(COMPLETED)).isFalse();
        assertThat(STARTED.canMoveTo(MATCHED)).isFalse();
        assertThat(COMPLETED.canMoveTo(REQUESTED)).isFalse();
        assertThat(STARTED.canMoveTo(REQUESTED)).isFalse();
    }

    @Test
    void aDriverCancellationSendsAMatchedOrArrivedRideBackToRequested() {
        assertThat(MATCHED.canMoveTo(REQUESTED)).isTrue();
        assertThat(ARRIVED.canMoveTo(REQUESTED)).isTrue();
        assertThat(REQUESTED.canMoveTo(REQUESTED)).isFalse();
    }

    @Test
    void aNoShowIsPossibleOnlyOnceTheDriverHasArrived() {
        assertThat(ARRIVED.canMoveTo(NO_SHOW)).isTrue();
        assertThat(List.of(REQUESTED, MATCHED, STARTED, COMPLETED, CANCELLED, EXPIRED)).noneMatch(s -> s.canMoveTo(NO_SHOW));
    }

    @Test
    void cancellationIsPossibleOnlyBeforeTheTripStarts() {
        assertThat(List.of(REQUESTED, MATCHED, ARRIVED)).allMatch(s -> s.canMoveTo(CANCELLED));
        assertThat(STARTED.canMoveTo(CANCELLED)).isFalse();
    }

    @Test
    void onlyAWaitingRideCanExpire() {
        assertThat(REQUESTED.canMoveTo(EXPIRED)).isTrue();
        assertThat(List.of(MATCHED, ARRIVED, STARTED, COMPLETED, CANCELLED)).noneMatch(s -> s.canMoveTo(EXPIRED));
    }

    @Test
    void terminalStatesGoNowhere() {
        for (BookingStatus terminal : List.of(COMPLETED, CANCELLED, EXPIRED, NO_SHOW)) {
            assertThat(terminal.isTerminal()).isTrue();
            for (BookingStatus any : BookingStatus.values()) {
                assertThat(terminal.canMoveTo(any)).isFalse();
            }
        }
    }

    @Test
    void activeStatesAreTheNonTerminalOnes() {
        assertThat(BookingStatus.values()).filteredOn(s -> !s.isTerminal())
                .containsExactly(REQUESTED, MATCHED, ARRIVED, STARTED);
    }
}
