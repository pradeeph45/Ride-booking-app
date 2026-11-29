package com.ridebooking.booking.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ridebooking.booking.BookingIntegrationTest;
import com.ridebooking.booking.domain.Booking;
import com.ridebooking.booking.domain.Invoice;
import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

/** Fares include tax: the invoice shows how much of the total is tax, and the parts always add up to the total. */
@TestPropertySource(properties = "ridebooking.payments.tax-rate=0.05")
class InvoiceTaxIT extends BookingIntegrationTest {

    @Test
    void theTaxIsThePartOfTheTotalThatIsTax() throws Exception {
        UUID alice = UUID.randomUUID();
        UUID dave = UUID.randomUUID();
        UUID ride = startedTrip(alice, dave);
        mvc.perform(post("/bookings/" + ride + "/complete").with(driver(dave))).andExpect(status().isOk());

        Booking booking = bookings.findById(ride).orElseThrow();
        Invoice invoice = invoices.findByBookingId(ride).orElseThrow();

        assertThat(invoice.getTaxRate()).isEqualByComparingTo("0.05");
        assertThat(invoice.getTotal()).isEqualByComparingTo(booking.getFinalFare());
        BigDecimal expectedSubtotal = booking.getFinalFare().divide(new BigDecimal("1.05"), 2, java.math.RoundingMode.HALF_UP);
        assertThat(invoice.getSubtotal()).isEqualByComparingTo(expectedSubtotal);
        assertThat(invoice.getSubtotal().add(invoice.getTaxAmount())).isEqualByComparingTo(invoice.getTotal());
        assertThat(invoice.getTaxAmount()).isPositive();
    }
}
