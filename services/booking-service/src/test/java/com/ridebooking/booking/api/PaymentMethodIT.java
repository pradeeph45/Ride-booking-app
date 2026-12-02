package com.ridebooking.booking.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.ridebooking.booking.BookingIntegrationTest;
import com.ridebooking.booking.domain.RiderPaymentMethodRepository;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

/** Saving a card (with the simulated provider): two steps, riders only, nothing about a card is ever stored. */
class PaymentMethodIT extends BookingIntegrationTest {

    @Autowired RiderPaymentMethodRepository methods;

    final UUID alice = UUID.randomUUID();
    final UUID bob = UUID.randomUUID();

    private String confirmBody(String setupId) {
        return "{\"setupId\":\"" + setupId + "\"}";
    }

    private String begin(UUID who) throws Exception {
        String body = mvc.perform(post("/payments/method/setup").with(rider(who))).andExpect(status().isOk())
                .andExpect(jsonPath("$.clientSecret").isNotEmpty()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.setupId");
    }

    @Test
    void aRiderSavesACardInTwoSteps() throws Exception {
        mvc.perform(get("/payments/method").with(rider(alice))).andExpect(jsonPath("$.saved").value(false));

        String setupId = begin(alice);
        mvc.perform(post("/payments/method/confirm").with(rider(alice)).contentType(MediaType.APPLICATION_JSON).content(confirmBody(setupId)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.saved").value(true));

        mvc.perform(get("/payments/method").with(rider(alice))).andExpect(jsonPath("$.saved").value(true));
        assertThat(methods.findById(alice).orElseThrow().hasPaymentMethod()).isTrue();
    }

    @Test
    void startingTwiceReusesTheSameCustomer() throws Exception {
        begin(alice);
        String first = methods.findById(alice).orElseThrow().getProviderCustomerId();
        begin(alice);

        assertThat(methods.findById(alice).orElseThrow().getProviderCustomerId()).isEqualTo(first);
        assertThat(methods.count()).isEqualTo(1);
    }

    @Test
    void confirmingWithoutStartingOrWithAnUnfinishedSetupIsRefused() throws Exception {
        mvc.perform(post("/payments/method/confirm").with(rider(bob)).contentType(MediaType.APPLICATION_JSON).content(confirmBody("SIM-SETUP-abcd1234")))
                .andExpect(status().isBadRequest());

        begin(bob);
        mvc.perform(post("/payments/method/confirm").with(rider(bob)).contentType(MediaType.APPLICATION_JSON).content(confirmBody("not-a-real-setup")))
                .andExpect(status().isBadRequest());
        assertThat(methods.findById(bob).orElseThrow().hasPaymentMethod()).isFalse();
    }

    @Test
    void aRiderCanRemoveTheirCard() throws Exception {
        String setupId = begin(alice);
        mvc.perform(post("/payments/method/confirm").with(rider(alice)).contentType(MediaType.APPLICATION_JSON).content(confirmBody(setupId)))
                .andExpect(status().isOk());

        mvc.perform(delete("/payments/method").with(rider(alice))).andExpect(status().isNoContent());

        mvc.perform(get("/payments/method").with(rider(alice))).andExpect(jsonPath("$.saved").value(false));
    }

    @Test
    void driversAndAdminsCannotUseIt() throws Exception {
        mvc.perform(post("/payments/method/setup").with(driver(UUID.randomUUID()))).andExpect(status().isForbidden());
        mvc.perform(post("/payments/method/setup").with(admin(UUID.randomUUID()))).andExpect(status().isForbidden());
        mvc.perform(post("/payments/method/setup")).andExpect(status().isUnauthorized());
    }
}
