package com.ridebooking.booking.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.ridebooking.booking.BookingIntegrationTest;
import com.ridebooking.booking.domain.BookingStatus;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

/** Parcel delivery end to end: pricing, who sees what, and the delivery-code handover. */
class ParcelDeliveryIT extends BookingIntegrationTest {

    final UUID alice = UUID.randomUUID();
    final UUID dave = UUID.randomUUID();
    final UUID mallory = UUID.randomUUID();

    private static String parcelJson(String size, double weight) {
        return """
                {"senderName":"Asha","senderPhone":"+919800000001","receiverName":"Ravi","receiverPhone":"+919800000002",
                 "size":"%s","weightKg":%s,"description":"Documents","notes":"Ring the bell"}""".formatted(size, weight);
    }

    private ResultActions sendParcel(UUID rider, String vehicle, String size, double weight, String key) throws Exception {
        String body = """
                {"serviceType":"%s",
                 "pickup":{"lat":12.9756,"lng":77.6050,"address":"MG Road"},
                 "drop":{"lat":12.9352,"lng":77.6245,"address":"Koramangala"},
                 "parcel":%s}""".formatted(vehicle, parcelJson(size, weight));
        var req = post("/bookings").with(rider(rider)).contentType(MediaType.APPLICATION_JSON).content(body);
        if (key != null) {
            req = req.header("Idempotency-Key", key);
        }
        return mvc.perform(req);
    }

    private UUID idOf(ResultActions r) throws Exception {
        return UUID.fromString(JsonPath.read(r.andReturn().getResponse().getContentAsString(), "$.id"));
    }

    private String deliveryCodeSeenBy(UUID rider, UUID booking) throws Exception {
        String body = mvc.perform(get("/bookings/" + booking).with(rider(rider))).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.parcel.deliveryCode");
    }

    /** A parcel booked, accepted by dave, collected (arrive + start). Returns the booking id. */
    private UUID collectedParcel() throws Exception {
        UUID parcel = idOf(sendParcel(alice, "AUTO", "MEDIUM", 4, null).andExpect(status().isCreated()));
        accept(dave, parcel).andExpect(status().isOk());
        for (String step : java.util.List.of("arrive", "start")) {
            mvc.perform(post("/bookings/" + parcel + "/" + step).with(driver(dave))).andExpect(status().isOk());
        }
        return parcel;
    }

    private ResultActions complete(UUID booking, UUID driverId, String code) throws Exception {
        var req = post("/bookings/" + booking + "/complete").with(driver(driverId));
        return mvc.perform(code == null ? req
                : req.contentType(MediaType.APPLICATION_JSON).content("{\"deliveryCode\":\"" + code + "\"}"));
    }

    private static String wrongCodeFor(String real) {
        return real.equals("0000") ? "0001" : "0000";
    }

    // ---- price and validation

    @Test
    void parcelPricesCoverOnlyVehiclesThatCanCarryItAndCostMoreThanTheRide() throws Exception {
        String rideBody = mvc.perform(post("/bookings/estimate").contentType(MediaType.APPLICATION_JSON).with(rider(alice))
                        .content("{\"pickup\":{\"lat\":12.9756,\"lng\":77.6050},\"drop\":{\"lat\":12.9352,\"lng\":77.6245}}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        double autoRide = ((Number) ((net.minidev.json.JSONArray) JsonPath.read(rideBody, "$[?(@.serviceType=='AUTO')].fare")).get(0)).doubleValue();

        mvc.perform(post("/bookings/estimate").contentType(MediaType.APPLICATION_JSON).with(rider(alice))
                        .content("{\"pickup\":{\"lat\":12.9756,\"lng\":77.6050},\"drop\":{\"lat\":12.9352,\"lng\":77.6245},\"parcelSize\":\"LARGE\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2)) // no bike for a large parcel
                .andExpect(jsonPath("$[0].serviceType").value("AUTO"))
                .andExpect(jsonPath("$[0].fare").value(org.hamcrest.Matchers.closeTo(autoRide * 1.60, 0.01)));
    }

    @Test
    void impossibleParcelsAreRefusedAndNothingIsSaved() throws Exception {
        sendParcel(alice, "BIKE", "LARGE", 10, null).andExpect(status().isBadRequest());      // too big for a bike
        sendParcel(alice, "AUTO", "SMALL", 9, null).andExpect(status().isBadRequest());       // too heavy for small
        sendParcel(alice, "CAR_SEDAN", "SMALL", 1, null).andExpect(status().isBadRequest());  // no premium cars
        assertThat(bookings.count()).isZero();
    }

    @Test
    void aBadPhoneNumberFailsValidation() throws Exception {
        String body = """
                {"serviceType":"AUTO","pickup":{"lat":12.9756,"lng":77.6050},"drop":{"lat":12.9352,"lng":77.6245},
                 "parcel":{"senderName":"A","senderPhone":"not-a-phone","receiverName":"B","receiverPhone":"+919800000002",
                           "size":"SMALL","weightKg":1,"description":"x"}}""";

        mvc.perform(post("/bookings").with(rider(alice)).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    // ---- who sees what

    @Test
    void theRiderSeesTheCodeTheDriverSeesContactsButNotTheCodeAndStrangersSeeNothing() throws Exception {
        UUID parcel = idOf(sendParcel(alice, "AUTO", "MEDIUM", 4, null).andExpect(status().isCreated()));

        mvc.perform(get("/bookings/" + parcel).with(rider(alice)))
                .andExpect(jsonPath("$.parcel.deliveryCode").value(org.hamcrest.Matchers.matchesPattern("[0-9]{4}")))
                .andExpect(jsonPath("$.parcel.receiverPhone").value("+919800000002"));

        accept(dave, parcel).andExpect(status().isOk())
                .andExpect(jsonPath("$.parcel.receiverPhone").value("+919800000002"))
                .andExpect(jsonPath("$.parcel.deliveryCode").doesNotExist());
        mvc.perform(get("/bookings/" + parcel).with(driver(dave)))
                .andExpect(jsonPath("$.parcel.deliveryCode").doesNotExist());

        mvc.perform(get("/bookings/" + parcel).with(rider(mallory))).andExpect(status().isNotFound());
    }

    // ---- the handover

    @Test
    void theRightCodeCompletesTheDeliveryAtTheQuotedPriceAndARetryNeedsNoCode() throws Exception {
        UUID parcel = collectedParcel();
        String code = deliveryCodeSeenBy(alice, parcel);

        complete(parcel, dave, code).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.fareSource").value("ESTIMATE"));
        complete(parcel, dave, null).andExpect(status().isOk()); // a retry of the same completion

        var done = bookings.findById(parcel).orElseThrow();
        assertThat(done.getStatus()).isEqualTo(BookingStatus.COMPLETED);
        assertThat(done.getFinalFare()).isEqualByComparingTo(done.getEstimatedFare());
    }

    @Test
    void completingWithoutOrWithAWrongCodeIsRefusedAndTheParcelStaysInTransit() throws Exception {
        UUID parcel = collectedParcel();
        String code = deliveryCodeSeenBy(alice, parcel);

        complete(parcel, dave, null).andExpect(status().isBadRequest());
        complete(parcel, dave, wrongCodeFor(code)).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("WRONG_DELIVERY_CODE"));

        assertThat(bookings.findById(parcel).orElseThrow().getStatus()).isEqualTo(BookingStatus.STARTED);
        // the wrong guess was counted even though that request failed
        mvc.perform(get("/bookings/" + parcel).with(rider(alice))).andExpect(jsonPath("$.parcel.failedCodeAttempts").value(1));
    }

    @Test
    void afterTooManyWrongCodesEvenTheRightOneIsRefused() throws Exception {
        UUID parcel = collectedParcel();
        String code = deliveryCodeSeenBy(alice, parcel);

        for (int i = 0; i < 4; i++) {
            complete(parcel, dave, wrongCodeFor(code)).andExpect(status().isUnprocessableEntity());
        }
        complete(parcel, dave, wrongCodeFor(code)).andExpect(status().isLocked()); // the 5th wrong try locks it
        complete(parcel, dave, code).andExpect(status().isLocked());

        assertThat(bookings.findById(parcel).orElseThrow().getStatus()).isEqualTo(BookingStatus.STARTED);
    }

    @Test
    void anotherDriverCannotCompleteSomeoneElsesParcel() throws Exception {
        UUID parcel = collectedParcel();
        String code = deliveryCodeSeenBy(alice, parcel);

        complete(parcel, UUID.randomUUID(), code).andExpect(status().isNotFound());
    }

    @Test
    void anOrdinaryRideNeverNeedsACode() throws Exception {
        UUID ride = startedTrip(alice, dave);

        complete(ride, dave, null).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("COMPLETED"));
    }

    @Test
    void retriesOfAParcelBookingDoNotCreateASecondOneAndAChangedParcelIsRefused() throws Exception {
        UUID first = idOf(sendParcel(alice, "AUTO", "SMALL", 1, "parcel-key-0001").andExpect(status().isCreated()));
        UUID again = idOf(sendParcel(alice, "AUTO", "SMALL", 1, "parcel-key-0001").andExpect(status().isOk()));
        sendParcel(alice, "AUTO", "MEDIUM", 1, "parcel-key-0001").andExpect(status().is4xxClientError()); // different parcel

        assertThat(again).isEqualTo(first);
        assertThat(bookings.count()).isEqualTo(1);
    }

    // ---- the receiver is texted

    @Test
    void theReceiverIsToldTheCodeWhenTheParcelIsCollectedAndWhenItIsDelivered() throws Exception {
        UUID parcel = collectedParcel();
        String code = deliveryCodeSeenBy(alice, parcel);

        assertThat(receiverTexts.sent()).hasSize(1);
        assertThat(receiverTexts.sent().get(0).phone()).isEqualTo("+919800000002");
        assertThat(receiverTexts.sent().get(0).message()).contains("Ravi").contains("Asha").contains(code);

        complete(parcel, dave, code).andExpect(status().isOk());
        complete(parcel, dave, null).andExpect(status().isOk()); // a retry

        assertThat(receiverTexts.sent()).hasSize(2); // delivered, once
        assertThat(receiverTexts.sent().get(1).message()).contains("delivered").doesNotContain(code);
    }

    @Test
    void aWrongCodeSendsNothingToTheReceiverAndAnOrdinaryRideNeverTextsAnyone() throws Exception {
        UUID parcel = collectedParcel();
        receiverTexts.clear();

        complete(parcel, dave, wrongCodeFor(deliveryCodeSeenBy(alice, parcel))).andExpect(status().isUnprocessableEntity());
        assertThat(receiverTexts.sent()).isEmpty();

        startedTrip(UUID.randomUUID(), UUID.randomUUID());
        assertThat(receiverTexts.sent()).isEmpty();
    }

    @Test
    void aTextingProviderThatIsDownNeverBlocksTheDelivery() throws Exception {
        receiverTexts.failing(true);
        UUID parcel = collectedParcel(); // pickup still works with the provider down
        String code = deliveryCodeSeenBy(alice, parcel);

        complete(parcel, dave, code).andExpect(status().isOk());
        assertThat(bookings.findById(parcel).orElseThrow().getStatus()).isEqualTo(BookingStatus.COMPLETED);
    }
}
