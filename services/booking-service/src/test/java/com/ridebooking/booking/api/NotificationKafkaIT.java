package com.ridebooking.booking.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ridebooking.booking.BookingIntegrationTest;
import com.ridebooking.booking.application.notifications.BookingEvent;
import com.ridebooking.booking.application.notifications.BookingEvent.Type;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.kafka.core.KafkaTemplate;
import org.testcontainers.kafka.ConfluentKafkaContainer;

/**
 * The real path against a real broker: outbox -> relay -> Kafka topic -> consumer -> inbox. Everything else about
 * notifications is tested without a broker in NotificationIT.
 */
@SpringBootTest(properties = {
        "BOOKING_DB_PASSWORD=overridden-by-testcontainers",
        "BOOKING_CLIENT_SECRET=unused-in-tests",
        "ridebooking.matching.enabled=false",
        "ridebooking.notifications.kafka=true",
        "ridebooking.notifications.relay-interval=200ms"})
@AutoConfigureMockMvc
@Import({BookingIntegrationTest.Infrastructure.class, NotificationKafkaIT.Broker.class})
class NotificationKafkaIT extends BookingIntegrationTest {

    @TestConfiguration(proxyBeanMethods = false)
    static class Broker {
        @Bean
        @ServiceConnection
        ConfluentKafkaContainer kafka() {
            return new ConfluentKafkaContainer("confluentinc/cp-kafka:7.4.0");
        }
    }

    @Autowired KafkaTemplate<String, String> kafka;

    final UUID alice = UUID.randomUUID();
    final UUID dave = UUID.randomUUID();

    private static void awaitTrue(BooleanSupplier condition, String what) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 45_000;
        while (System.currentTimeMillis() < deadline) {
            if (condition.getAsBoolean()) {
                return;
            }
            Thread.sleep(200);
        }
        throw new AssertionError("Timed out waiting for: " + what);
    }

    private long inbox(UUID user) {
        return notifications.findAll().stream().filter(n -> n.getUserId().equals(user)).count();
    }

    @Test
    void aTripsEventsTravelThroughKafkaIntoTheInboxes() throws Exception {
        UUID ride = startedTrip(alice, dave);
        mvc.perform(post("/bookings/" + ride + "/complete").with(driver(dave))).andExpect(status().isOk());

        awaitTrue(() -> inbox(alice) == 5 && inbox(dave) == 1, "the rider's 5 and the driver's 1 notifications");

        assertThat(outbox.countByPublishedAtIsNull()).isZero();                   // every event was acknowledged and marked
        assertThat(outbox.findAll()).allSatisfy(e -> {
            assertThat(e.getPublishedAt()).isNotNull();
            assertThat(e.getAttempts()).isGreaterThanOrEqualTo(1);
        });
    }

    @Test
    void anEventKafkaDeliversTwiceStillCreatesOneNotification() throws Exception {
        UUID user = UUID.randomUUID();
        BookingEvent event = new BookingEvent(UUID.randomUUID(), Type.RIDE_EXPIRED, UUID.randomUUID(), user, null,
                BigDecimal.ZERO, "INR", null, Instant.now());

        kafka.send("booking-events", event.bookingId().toString(), event.toJson()).get();
        awaitTrue(() -> inbox(user) == 1, "the first copy");
        kafka.send("booking-events", event.bookingId().toString(), event.toJson()).get();   // a redelivery
        kafka.send("booking-events", "poison", "this is not an event").get();                // and a bad message after it
        UUID other = UUID.randomUUID();
        BookingEvent next = new BookingEvent(UUID.randomUUID(), Type.RIDE_EXPIRED, UUID.randomUUID(), other, null,
                null, "INR", null, Instant.now());
        kafka.send("booking-events", next.bookingId().toString(), next.toJson()).get();

        awaitTrue(() -> inbox(other) == 1, "the message after the bad one (the topic is not blocked)");
        assertThat(inbox(user)).isEqualTo(1);
    }
}
