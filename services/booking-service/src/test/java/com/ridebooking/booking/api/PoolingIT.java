package com.ridebooking.booking.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.ridebooking.booking.BookingIntegrationTest;
import com.ridebooking.booking.application.matching.MatchingService;
import com.ridebooking.booking.domain.Booking;
import com.ridebooking.booking.domain.BookingStatus;
import com.ridebooking.booking.domain.ServiceType;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

/** Shared rides: pricing, who is offered to the car already carrying riders, the group, and what is never shared. */
class PoolingIT extends BookingIntegrationTest {

    @Autowired MatchingService matching;

    final UUID alice = UUID.randomUUID();
    final UUID bob = UUID.randomUUID();
    final UUID carol = UUID.randomUUID();
    final UUID dave = UUID.randomUUID();   // the driver

    static final String SAME_TRIP = """
            "pickup":{"lat":12.9756,"lng":77.6050,"address":"MG Road"},
            "drop":{"lat":12.9352,"lng":77.6245,"address":"Koramangala"}""";
    static final String FAR_TRIP = """
            "pickup":{"lat":12.9756,"lng":77.6050,"address":"MG Road"},
            "drop":{"lat":13.1000,"lng":77.5900,"address":"Yelahanka"}""";

    private ResultActions bookShared(UUID rider, String trip, String type) throws Exception {
        return mvc.perform(post("/bookings").with(rider(rider)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"serviceType\":\"" + type + "\"," + trip + ",\"pool\":true}"));
    }

    private UUID sharedRide(UUID rider) throws Exception {
        return UUID.fromString(JsonPath.read(bookShared(rider, SAME_TRIP, "CAR_MINI").andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.id"));
    }

    private Booking reload(UUID id) {
        return bookings.findById(id).orElseThrow();
    }

    private void step(UUID booking, String action) throws Exception {
        mvc.perform(post("/bookings/" + booking + "/" + action).with(driver(dave))).andExpect(status().isOk());
    }

    /** alice's shared ride, offered to and accepted by dave. */
    private UUID carWithAlice() throws Exception {
        directory.place(dave, ServiceType.CAR_MINI, 12.9760, 77.6055);
        UUID ride = sharedRide(alice);
        assertThat(matching.tick()).isEqualTo(1);
        accept(dave, ride).andExpect(status().isOk());
        return ride;
    }

    // ---- price and rules

    @Test
    void aSharedFareIsCheaperAndBikesCannotBeShared() throws Exception {
        String normal = mvc.perform(post("/bookings/estimate").with(rider(alice)).contentType(MediaType.APPLICATION_JSON)
                .content("{" + SAME_TRIP + "}")).andReturn().getResponse().getContentAsString();
        double miniNormal = ((Number) ((net.minidev.json.JSONArray) JsonPath.read(normal, "$[?(@.serviceType=='CAR_MINI')].fare")).get(0)).doubleValue();

        String shared = mvc.perform(post("/bookings/estimate").with(rider(alice)).contentType(MediaType.APPLICATION_JSON)
                .content("{" + SAME_TRIP + ",\"pool\":true}")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        double miniShared = ((Number) ((net.minidev.json.JSONArray) JsonPath.read(shared, "$[?(@.serviceType=='CAR_MINI')].fare")).get(0)).doubleValue();
        assertThat(miniShared).isEqualTo(Math.round(miniNormal * 0.70 * 100) / 100.0);
        assertThat((net.minidev.json.JSONArray) JsonPath.read(shared, "$[?(@.serviceType=='BIKE')]")).isEmpty();
    }

    @Test
    void sharingIsRefusedForBikesParcelsAndScheduledRides() throws Exception {
        bookShared(alice, SAME_TRIP, "BIKE").andExpect(status().isBadRequest());
        mvc.perform(post("/bookings").with(rider(alice)).contentType(MediaType.APPLICATION_JSON).content(
                "{\"serviceType\":\"CAR_MINI\"," + SAME_TRIP + ",\"pool\":true,\"scheduledFor\":\""
                        + clock.instant().plus(java.time.Duration.ofHours(2)) + "\"}")).andExpect(status().isBadRequest());
        mvc.perform(post("/bookings").with(rider(alice)).contentType(MediaType.APPLICATION_JSON).content(
                "{\"serviceType\":\"CAR_MINI\"," + SAME_TRIP + ",\"pool\":true,\"parcel\":{\"senderName\":\"A\",\"senderPhone\":\"+919800000001\","
                        + "\"receiverName\":\"B\",\"receiverPhone\":\"+919800000002\",\"size\":\"SMALL\",\"weightKg\":1,\"description\":\"x\"}}"))
                .andExpect(status().isBadRequest());
        assertThat(bookings.count()).isZero();
    }

    // ---- matching and the group

    @Test
    void aSecondSharedRiderGoingTheSameWayIsOfferedToTheCarAndJoinsItsGroup() throws Exception {
        UUID first = carWithAlice();
        UUID second = sharedRide(bob);

        assertThat(matching.tick()).isEqualTo(1); // dave is busy with alice, but this is a shared ride going his way
        accept(dave, second).andExpect(status().isOk()).andExpect(jsonPath("$.pooled").value(true));

        assertThat(reload(second).getDriverId()).isEqualTo(dave);
        assertThat(reload(first).getPoolGroupId()).isNotNull().isEqualTo(reload(second).getPoolGroupId());
        assertThat(reload(first).getPoolGroupId()).isEqualTo(first); // the first rider's id names the group
    }

    @Test
    void aRiderWhoDidNotAskToShareIsNeverPutInTheSharedCar() throws Exception {
        carWithAlice();
        UUID solo = bookRide(carol); // an ordinary ride, same route

        assertThat(matching.tick()).isZero(); // dave is busy and the ride is not shareable

        assertThat(reload(solo).getStatus()).isEqualTo(BookingStatus.REQUESTED);
    }

    @Test
    void aSharedRiderGoingAnotherWayIsNotOfferedToTheCar() throws Exception {
        carWithAlice();
        UUID far = UUID.fromString(JsonPath.read(bookShared(bob, FAR_TRIP, "CAR_MINI").andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.id"));

        assertThat(matching.tick()).isZero();

        assertThat(reload(far).getStatus()).isEqualTo(BookingStatus.REQUESTED);
    }

    @Test
    void theCarTakesAtMostThreeRiders() throws Exception {
        UUID first = carWithAlice();
        for (UUID rider : java.util.List.of(bob, carol)) {
            UUID ride = sharedRide(rider);
            assertThat(matching.tick()).isEqualTo(1);
            accept(dave, ride).andExpect(status().isOk());
        }
        UUID fourth = sharedRide(UUID.randomUUID());

        assertThat(matching.tick()).isZero();

        assertThat(reload(fourth).getStatus()).isEqualTo(BookingStatus.REQUESTED);
        assertThat(bookings.findAll().stream().filter(b -> first.equals(b.getPoolGroupId())).count()).isEqualTo(3);
    }

    @Test
    void onceTheFirstRiderIsOnBoardNobodyElseIsAdded() throws Exception {
        UUID first = carWithAlice();
        step(first, "arrive");
        step(first, "start");
        UUID late = sharedRide(bob);

        assertThat(matching.tick()).isZero();

        assertThat(reload(late).getStatus()).isEqualTo(BookingStatus.REQUESTED);
    }

    @Test
    void aStaleOfferIsRefusedAtAcceptIfTheCarCanNoLongerTakeTheRider() throws Exception {
        UUID first = carWithAlice();
        UUID late = sharedRide(bob);
        var offer = offerTo(late, dave); // offered while the car was open...
        step(first, "arrive");
        step(first, "start");            // ...but alice has since been picked up

        mvc.perform(post("/offers/" + offer.getId() + "/accept").with(driver(dave)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("POOL_NOT_AVAILABLE"));

        assertThat(reload(late).getDriverId()).isNull();
    }

    // ---- the trip

    @Test
    void eachRiderIsDroppedAndChargedTheirOwnQuotedSharedFare() throws Exception {
        UUID first = carWithAlice();
        UUID second = sharedRide(bob);
        matching.tick();
        accept(dave, second).andExpect(status().isOk());

        for (UUID ride : java.util.List.of(first, second)) {
            step(ride, "arrive");
        }
        for (UUID ride : java.util.List.of(first, second)) {
            step(ride, "start");
        }
        for (UUID ride : java.util.List.of(second, first)) { // dropped in any order
            mvc.perform(post("/bookings/" + ride + "/complete").with(driver(dave)))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("COMPLETED"))
                    .andExpect(jsonPath("$.fareSource").value("ESTIMATE"));
        }

        assertThat(reload(first).getFinalFare()).isEqualByComparingTo(reload(first).getEstimatedFare());
        assertThat(reload(second).getFinalFare()).isEqualByComparingTo(reload(second).getEstimatedFare());
    }

    @Test
    void bothRidersSeeTheCarOnTheMap() throws Exception {
        UUID first = carWithAlice();
        UUID second = sharedRide(bob);
        matching.tick();
        accept(dave, second).andExpect(status().isOk());

        var trips = redis.opsForSet().members("tracking:driver-trips:" + dave);

        assertThat(trips).containsExactlyInAnyOrder(first.toString(), second.toString());
        for (UUID ride : java.util.List.of(first, second)) {
            assertThat(redis.hasKey("tracking:booking:" + ride)).isTrue();
        }
    }

    @Test
    void whenTheDriverGivesUpOneRiderTheOthersKeepTheirCar() throws Exception {
        UUID first = carWithAlice();
        UUID second = sharedRide(bob);
        matching.tick();
        accept(dave, second).andExpect(status().isOk());

        mvc.perform(post("/bookings/" + second + "/driver-cancel").with(driver(dave))).andExpect(status().isOk());

        assertThat(reload(second).getStatus()).isEqualTo(BookingStatus.REQUESTED);
        assertThat(reload(second).getPoolGroupId()).isNull();
        assertThat(reload(first).getStatus()).isEqualTo(BookingStatus.MATCHED);
        assertThat(reload(first).getDriverId()).isEqualTo(dave);
        assertThat(redis.opsForSet().members("tracking:driver-trips:" + dave)).containsExactly(first.toString());
        mvc.perform(get("/bookings/" + first).with(rider(alice))).andExpect(jsonPath("$.status").value("MATCHED"));
    }
}
