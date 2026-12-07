package com.ridebooking.booking.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.ridebooking.booking.BookingIntegrationTest;
import com.ridebooking.booking.domain.ServiceType;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.ResultActions;

/** Surge pricing, switched on: demand against drivers near the pickup raises the fare, and riders are never charged more than they saw. */
@TestPropertySource(properties = "ridebooking.surge.enabled=true")
class SurgePricingIT extends BookingIntegrationTest {

    static final String TRIP = """
            "pickup":{"lat":12.9756,"lng":77.6050,"address":"MG Road"},
            "drop":{"lat":12.9352,"lng":77.6245,"address":"Koramangala"}""";

    private double miniFare() throws Exception {
        String body = mvc.perform(post("/bookings/estimate").with(rider(UUID.randomUUID())).contentType(MediaType.APPLICATION_JSON)
                        .content("{" + TRIP + "}")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return ((Number) ((net.minidev.json.JSONArray) JsonPath.read(body, "$[?(@.serviceType=='CAR_MINI')].fare")).get(0)).doubleValue();
    }

    private double miniSurge() throws Exception {
        String body = mvc.perform(post("/bookings/estimate").with(rider(UUID.randomUUID())).contentType(MediaType.APPLICATION_JSON)
                        .content("{" + TRIP + "}")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return ((Number) ((net.minidev.json.JSONArray) JsonPath.read(body, "$[?(@.serviceType=='CAR_MINI')].surgeMultiplier")).get(0)).doubleValue();
    }

    private ResultActions bookWithExpectedFare(UUID rider, Double expected, String key) throws Exception {
        String body = "{\"serviceType\":\"CAR_MINI\"," + TRIP + (expected == null ? "" : ",\"expectedFare\":" + expected) + "}";
        var req = post("/bookings").with(rider(rider)).contentType(MediaType.APPLICATION_JSON).content(body);
        return mvc.perform(key == null ? req : req.header("Idempotency-Key", key));
    }

    /** Puts one driver on the map and {@code n} other riders' requests in the queue. */
    private void crowd(int n) throws Exception {
        directory.place(UUID.randomUUID(), ServiceType.CAR_MINI, 12.9760, 77.6055);
        for (int i = 0; i < n; i++) {
            bookRide(UUID.randomUUID());
        }
        clock.advance(Duration.ofMinutes(1)); // past the cached driver count, so the next price check looks again
    }

    @Test
    void withPlentyOfDriversThePriceIsNormal() throws Exception {
        directory.place(UUID.randomUUID(), ServiceType.CAR_MINI, 12.9760, 77.6055);
        directory.place(UUID.randomUUID(), ServiceType.CAR_MINI, 12.9761, 77.6056);

        assertThat(miniSurge()).isEqualTo(1.0);
    }

    @Test
    void manyOpenRequestsForOneDriverRaiseTheFareAndTheBookingKeepsTheMultiplier() throws Exception {
        crowd(5); // the 5 earlier requests each saw a rising price; now 5 waiting for 1 driver
        double surged = miniSurge();
        assertThat(surged).isGreaterThan(1.0);

        UUID id = UUID.fromString(JsonPath.read(bookWithExpectedFare(UUID.randomUUID(), null, null).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.id"));

        assertThat(bookings.findById(id).orElseThrow().getSurgeMultiplier().doubleValue()).isGreaterThan(1.0);
    }

    @Test
    void aRiderIsRefusedIfTheFareWentUpSinceTheySawItAndNothingIsSaved() throws Exception {
        directory.place(UUID.randomUUID(), ServiceType.CAR_MINI, 12.9760, 77.6055);
        double seen = miniFare();
        for (int i = 0; i < 6; i++) {
            bookRide(UUID.randomUUID()); // demand builds up AFTER the rider looked
        }
        clock.advance(Duration.ofMinutes(1));
        long before = bookings.count();

        bookWithExpectedFare(UUID.randomUUID(), seen, null).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("FARE_CHANGED"));

        assertThat(bookings.count()).isEqualTo(before);
    }

    @Test
    void aRiderWhoAcceptsTheCurrentFareIsBooked() throws Exception {
        crowd(6);
        double current = miniFare();

        bookWithExpectedFare(UUID.randomUUID(), current, null).andExpect(status().isCreated());
    }

    @Test
    void aRetryOfAnAlreadyMadeBookingIsNotBlockedWhenSurgeStartsInTheMeantime() throws Exception {
        directory.place(UUID.randomUUID(), ServiceType.CAR_MINI, 12.9760, 77.6055);
        UUID rider = UUID.randomUUID();
        double seen = miniFare();
        UUID first = UUID.fromString(JsonPath.read(bookWithExpectedFare(rider, seen, "surge-key-0001").andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.id"));
        for (int i = 0; i < 6; i++) {
            bookRide(UUID.randomUUID());
        }
        clock.advance(Duration.ofMinutes(1));

        // the response to the first call was lost; the app retries with the same key and the same fare it saw
        UUID again = UUID.fromString(JsonPath.read(bookWithExpectedFare(rider, seen, "surge-key-0001").andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$.id"));

        assertThat(again).isEqualTo(first);
    }

    @Test
    void demandOlderThanTheWindowIsForgotten() throws Exception {
        crowd(6);
        assertThat(miniSurge()).isGreaterThan(1.0);

        clock.advance(Duration.ofMinutes(11));

        assertThat(miniSurge()).isEqualTo(1.0);
    }

    @Test
    void theKillSwitchStopsSurgeAtOnceAndDeletingItBringsSurgeBack() throws Exception {
        crowd(6);
        assertThat(miniSurge()).isGreaterThan(1.0);

        redis.opsForValue().set("surge:disabled", "1");
        assertThat(miniSurge()).isEqualTo(1.0);

        redis.delete("surge:disabled");
        assertThat(miniSurge()).isGreaterThan(1.0);
    }
}
