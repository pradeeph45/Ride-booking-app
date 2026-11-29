package com.ridebooking.booking.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ridebooking.booking.BookingIntegrationTest;
import com.ridebooking.booking.FakePaymentGateway.Mode;
import com.ridebooking.booking.domain.Booking;
import com.ridebooking.booking.domain.Invoice;
import com.ridebooking.booking.domain.Payment;
import com.ridebooking.booking.domain.PaymentStatus;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;

/** The rider is charged the final fare when the trip completes, gets one invoice, and can never be charged twice. */
class PaymentIT extends BookingIntegrationTest {

    final UUID alice = UUID.randomUUID();
    final UUID bob = UUID.randomUUID();
    final UUID dave = UUID.randomUUID();

    private UUID completedTrip(UUID rider, UUID driverId) throws Exception {
        UUID ride = startedTrip(rider, driverId);
        completeAgain(ride, driverId);
        return ride;
    }

    private void completeAgain(UUID ride, UUID driverId) throws Exception {
        mvc.perform(post("/bookings/" + ride + "/complete").with(driver(driverId))).andExpect(status().isOk());
    }

    private Payment paymentOf(UUID ride) {
        return payments.findByBookingId(ride).orElseThrow();
    }

    private <T> List<T> runTogether(List<Callable<T>> tasks) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(tasks.size())) {
            List<Future<T>> futures = tasks.stream().<Callable<T>>map(t -> () -> {
                start.await();
                return t.call();
            }).map(pool::submit).toList();
            start.countDown();
            List<T> out = new ArrayList<>();
            for (Future<T> f : futures) out.add(f.get());
            return out;
        }
    }

    // ---- the automatic charge ---------------------------------------------------------------------------

    @Test
    void completingATripChargesTheFinalFareAndIssuesTheInvoice() throws Exception {
        UUID ride = completedTrip(alice, dave);

        Booking booking = bookings.findById(ride).orElseThrow();
        Payment payment = paymentOf(ride);
        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.SUCCEEDED);
        assertThat(payment.getAmount()).isEqualByComparingTo(booking.getFinalFare());
        assertThat(payment.getRiderId()).isEqualTo(alice);
        assertThat(payment.getProviderRef()).startsWith("FAKE-");

        Invoice invoice = invoices.findByBookingId(ride).orElseThrow();
        assertThat(invoice.getInvoiceNumber()).isEqualTo("INV-000001");
        assertThat(invoice.getTotal()).isEqualByComparingTo(booking.getFinalFare());
        assertThat(invoice.getSubtotal().add(invoice.getTaxAmount())).isEqualByComparingTo(invoice.getTotal());
        assertThat(invoice.getFareSource().name()).isEqualTo("ESTIMATE");   // no GPS pings in this trip
    }

    @Test
    void theRiderReadsThePaymentAndTheInvoice() throws Exception {
        UUID ride = completedTrip(alice, dave);

        mvc.perform(get("/bookings/" + ride + "/payment").with(rider(alice))).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.amount").isNumber())
                .andExpect(jsonPath("$.currency").value("INR"));
        mvc.perform(get("/bookings/" + ride + "/invoice").with(rider(alice))).andExpect(status().isOk())
                .andExpect(jsonPath("$.invoiceNumber").value("INV-000001"))
                .andExpect(jsonPath("$.total").isNumber())
                .andExpect(jsonPath("$.driverId").doesNotExist());
    }

    @Test
    void invoiceNumbersRunOneTwoThreeWithoutGaps() throws Exception {
        UUID first = completedTrip(alice, dave);
        UUID second = completedTrip(bob, dave);

        assertThat(invoices.findByBookingId(first).orElseThrow().getInvoiceNumber()).isEqualTo("INV-000001");
        assertThat(invoices.findByBookingId(second).orElseThrow().getInvoiceNumber()).isEqualTo("INV-000002");
    }

    @Test
    void completingTwiceDoesNotChargeTwice() throws Exception {
        UUID ride = completedTrip(alice, dave);
        completeAgain(ride, dave);                                   // a retry of "complete"

        assertThat(gateway.calls()).isEqualTo(1);
        assertThat(payments.count()).isEqualTo(1);
        assertThat(invoices.count()).isEqualTo(1);
    }

    // ---- when the charge does not go through --------------------------------------------------------------

    @Test
    void aDeclinedCardDoesNotUndoTheTripAndCanBeRetried() throws Exception {
        gateway.mode(Mode.DECLINE);
        UUID ride = completedTrip(alice, dave);

        assertThat(bookings.findById(ride).orElseThrow().getStatus().name()).isEqualTo("COMPLETED");
        assertThat(paymentOf(ride).getStatus()).isEqualTo(PaymentStatus.FAILED);
        assertThat(paymentOf(ride).getFailureReason()).isEqualTo("Card declined");
        mvc.perform(get("/bookings/" + ride + "/invoice").with(rider(alice))).andExpect(status().isNoContent());   // nothing paid, nothing invoiced

        gateway.mode(Mode.APPROVE);
        mvc.perform(post("/bookings/" + ride + "/payment/retry").with(rider(alice))).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.attempts").value(2));
        mvc.perform(get("/bookings/" + ride + "/invoice").with(rider(alice))).andExpect(status().isOk());
    }

    @Test
    void ifTheProviderIsUnreachableTheTripStillCompletesAndPaymentStaysPending() throws Exception {
        gateway.mode(Mode.DOWN);
        UUID ride = completedTrip(alice, dave);

        assertThat(paymentOf(ride).getStatus()).isEqualTo(PaymentStatus.PENDING);
        assertThat(invoices.count()).isZero();

        gateway.mode(Mode.APPROVE);
        mvc.perform(post("/bookings/" + ride + "/payment/retry").with(rider(alice))).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"));
        assertThat(gateway.distinctCharges()).isEqualTo(1);
    }

    @Test
    void aTripWhoseAutomaticChargeNeverRanCanStillBePaid() throws Exception {
        UUID ride = completedTrip(alice, dave);
        payments.deleteAll();                                         // as if the charge never happened (e.g. a crash)
        invoices.deleteAll();

        mvc.perform(post("/bookings/" + ride + "/payment/retry").with(rider(alice))).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"));
        assertThat(invoices.findByBookingId(ride)).isPresent();
    }

    // ---- never twice --------------------------------------------------------------------------------------

    @Test
    void retryingAPaidTripReturnsTheSamePaymentAndDoesNotCallTheProvider() throws Exception {
        UUID ride = completedTrip(alice, dave);
        int callsBefore = gateway.calls();

        mvc.perform(post("/bookings/" + ride + "/payment/retry").with(rider(alice))).andExpect(status().isOk())
                .andExpect(header().string("Idempotent-Replayed", "true"))
                .andExpect(jsonPath("$.status").value("SUCCEEDED"));

        assertThat(gateway.calls()).isEqualTo(callsBefore);
    }

    @Test
    void manyRetriesAtOnceChargeAndInvoiceExactlyOnce() throws Exception {
        gateway.mode(Mode.DOWN);
        UUID ride = completedTrip(alice, dave);                       // PENDING: unknown outcome
        gateway.mode(Mode.APPROVE);

        runTogether(java.util.stream.IntStream.range(0, 10).<Callable<Integer>>mapToObj(i -> () ->
                mvc.perform(post("/bookings/" + ride + "/payment/retry").with(rider(alice))).andReturn().getResponse().getStatus()
        ).toList());

        assertThat(payments.count()).isEqualTo(1);
        assertThat(invoices.count()).isEqualTo(1);
        assertThat(paymentOf(ride).getStatus()).isEqualTo(PaymentStatus.SUCCEEDED);
        assertThat(gateway.distinctCharges()).isEqualTo(1);           // same idempotency key every time: one real charge
    }

    // ---- who may see what ---------------------------------------------------------------------------------

    @Test
    void onlyTheRiderOfATripSeesItsPaymentAndInvoice() throws Exception {
        UUID ride = completedTrip(alice, dave);

        for (var stranger : List.of(rider(bob), driver(dave))) {      // another rider, and even the trip's own driver
            mvc.perform(get("/bookings/" + ride + "/payment").with(stranger)).andExpect(status().isNotFound());
            mvc.perform(get("/bookings/" + ride + "/invoice").with(stranger)).andExpect(status().isNotFound());
            mvc.perform(post("/bookings/" + ride + "/payment/retry").with(stranger)).andExpect(status().isNotFound());
        }
    }

    @Test
    void nothingCanBePaidForBeforeTheTripIsCompleted() throws Exception {
        UUID ride = startedTrip(alice, dave);                         // started, not completed

        mvc.perform(get("/bookings/" + ride + "/payment").with(rider(alice))).andExpect(status().isNoContent());
        mvc.perform(post("/bookings/" + ride + "/payment/retry").with(rider(alice))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TRIP_NOT_COMPLETED"));
        assertThat(payments.count()).isZero();
    }

    @Test
    void myPaymentsListsOnlyMine() throws Exception {
        UUID mine = completedTrip(alice, dave);
        completedTrip(bob, dave);

        mvc.perform(get("/payments/me").with(rider(alice))).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].bookingId").value(mine.toString()));
    }

    @Test
    void theApiNeverExposesCardOrIdentityFields() throws Exception {
        UUID ride = completedTrip(alice, dave);

        String body = mvc.perform(get("/bookings/" + ride + "/payment").with(rider(alice))).andReturn().getResponse().getContentAsString();

        assertThat(body).doesNotContain("riderId").doesNotContain("card");
    }
}
