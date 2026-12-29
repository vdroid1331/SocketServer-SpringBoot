package com.example.ubersocketserver;

import com.example.contracts.App;
import com.example.contracts.BookingStatus;
import com.example.contracts.CurrencyCode;
import com.example.contracts.DriverLocationChanged;
import com.example.contracts.DriverPosition;
import com.example.contracts.GeoPoint;
import com.example.contracts.PaymentStatus;
import com.example.contracts.PaymentStatusChanged;
import com.example.contracts.RideAnswered;
import com.example.contracts.RideMessageSent;
import com.example.contracts.RideOffersChanged;
import com.example.contracts.RideStatusChanged;
import com.example.contracts.RideUpdated;
import com.example.contracts.ServiceType;
import com.example.contracts.SupportChatChanged;
import com.example.contracts.Topics;
import com.example.kafkasupport.EventSender;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.kafka.KafkaContainer;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Predicate;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Two copies of the service share one Kafka. Tokens in these tests look like "DRIVER-3" (role and user ID). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import({LiveUpdatesTest.Tokens.class, LiveUpdatesTest.Sent.class})
class LiveUpdatesTest {

    private static final String DRIVER_APP = "http://localhost:5174";
    private static final String RIDER_APP = "http://localhost:5173";
    private static final AtomicLong IDS = new AtomicLong(100);
    private static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:4.4.0");
    private static volatile Duration tokenLife = Duration.ofMinutes(5);
    private static ConfigurableApplicationContext secondCopy;

    @TestConfiguration(proxyBeanMethods = false)
    static class Tokens {

        @Bean
        JwtDecoder jwtDecoder() {
            return token -> {
                String[] parts = token.split("-");
                if (parts.length != 2) {
                    throw new BadJwtException("bad");
                }
                Instant expiresAt = Instant.now().plus(tokenLife);
                return Jwt.withTokenValue(token).header("alg", "RS256").subject(parts[1]).claim("roles", List.of(parts[0]))
                        .issuedAt(expiresAt.minusSeconds(900)).expiresAt(expiresAt).build();
            };
        }
    }

    /** Everything the service sent. */
    @TestConfiguration(proxyBeanMethods = false)
    static class Sent {

        final List<Object> events = new CopyOnWriteArrayList<>();

        @KafkaListener(topics = {Topics.RIDE_ACCEPTED, Topics.RIDE_DECLINED}, groupId = "test")
        void onAnswer(RideAnswered event) {
            events.add(event);
        }

        @KafkaListener(topics = Topics.DRIVER_POSITION, groupId = "test")
        void onPosition(DriverPosition event) {
            events.add(event);
        }

        <T> T await(Class<T> type, Predicate<T> wanted) {
            return Awaitility.await().atMost(Duration.ofSeconds(20)).pollInterval(Duration.ofMillis(50))
                    .until(() -> all(type, wanted).findFirst(), Optional::isPresent).orElseThrow();
        }

        <T> Stream<T> all(Class<T> type, Predicate<T> wanted) {
            return events.stream().filter(type::isInstance).map(type::cast).filter(wanted);
        }
    }

    @LocalServerPort
    private int port;
    @Autowired
    private EventSender kafka;
    @Autowired
    private Sent sent;
    @Autowired
    private LiveUpdates liveUpdates;

    @DynamicPropertySource
    static void kafka(DynamicPropertyRegistry registry) {
        KAFKA.start();
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
    }

    private static synchronized int secondPort() {
        if (secondCopy == null) {
            secondCopy = new SpringApplicationBuilder(UberSocketServerApplication.class, Tokens.class)
                    .run("--server.port=0", "--spring.kafka.bootstrap-servers=" + KAFKA.getBootstrapServers());
        }
        return Integer.parseInt(secondCopy.getEnvironment().getProperty("local.server.port"));
    }

    @AfterAll
    static void stop() {
        if (secondCopy != null) {
            secondCopy.close();
        }
    }

    private class Client implements WebSocket.Listener {
        final BlockingQueue<String> frames = new LinkedBlockingQueue<>();
        final WebSocket socket;
        private final StringBuilder text = new StringBuilder();

        Client(String token, String origin, int port) {
            WebSocket.Builder builder = HttpClient.newHttpClient().newWebSocketBuilder().header("Origin", origin);
            if (token != null) {
                builder.header("Authorization", "Bearer " + token);
            }
            socket = builder.buildAsync(URI.create("ws://localhost:" + port + "/ws"), this).join();
            send("CONNECT\naccept-version:1.2\nheart-beat:0,0");
        }

        void send(String headers, String... body) {
            socket.sendText(headers + "\n\n" + String.join("", body) + "\0", true).join();
        }

        void sendJson(String destination, String body) {
            send("SEND\ndestination:" + destination + "\ncontent-type:application/json", body);
        }

        String next() throws InterruptedException {
            return frames.poll(10, TimeUnit.SECONDS);
        }

        Client connected(String... subscriptions) throws InterruptedException {
            assertThat(next()).startsWith("CONNECTED");
            for (String destination : subscriptions) {
                send("SUBSCRIBE\nid:" + destination + "\ndestination:" + destination);
            }
            if (subscriptions.length > 0) {
                Thread.sleep(400); // the broker does not confirm subscriptions
            }
            return this;
        }

        @Override
        public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
            text.append(data); // a message can arrive in parts
            if (last) {
                frames.add(text.toString());
                text.setLength(0);
            }
            webSocket.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onClose(WebSocket webSocket, int status, String reason) {
            frames.add("CLOSED " + status);
            return null;
        }
    }

    private Client driver(long id, String... subscriptions) throws InterruptedException {
        return new Client("DRIVER-" + id, DRIVER_APP, port).connected(subscriptions);
    }

    @Test
    void needsATokenAndAKnownOrigin() {
        assertThatThrownBy(() -> new Client(null, DRIVER_APP, port)).hasRootCauseMessage("Unexpected HTTP response status code 401");
        assertThatThrownBy(() -> new Client("bad", DRIVER_APP, port)).hasRootCauseMessage("Unexpected HTTP response status code 401");
        assertThatThrownBy(() -> new Client("DRIVER-3", "https://evil.example", port)).hasRootCauseMessage("Unexpected HTTP response status code 403");
    }

    @Test
    void offersReachOnlyTheirDrivers() throws Exception {
        long offered = IDS.incrementAndGet();
        long other = IDS.incrementAndGet();
        Client first = driver(offered, "/user/queue/ride-offers");
        Client second = driver(other, "/user/queue/ride-offers");
        kafka.send(RideOffersChanged.open(9L, List.of(offered), new GeoPoint(28.6, 77.2), new GeoPoint(28.7, 77.3), 25000L, Instant.now(),
                new RideOffersChanged.Details(ServiceType.PARCEL, List.of(), 130, null, null, CurrencyCode.INR)));
        kafka.send(RideOffersChanged.closed(9L, List.of(offered)));
        assertThat(first.next()).contains("\"bookingId\":9", "\"open\":true", "\"latitude\":28.6", "\"service\":\"PARCEL\"", "\"surgePercent\":130").doesNotContain("driverIds");
        assertThat(first.next()).contains("\"open\":false");
        assertThat(second.frames.poll(500, TimeUnit.MILLISECONDS)).isNull();
    }

    @Test
    void updatesArriveInOrder() throws Exception {
        long id = IDS.incrementAndGet();
        Client driver = driver(id, "/user/queue/ride-status");
        for (int revision = 1; revision <= 1000; revision++) {
            liveUpdates.onStatus(RideStatusChanged.of(9L, 1L, id, BookingStatus.IN_RIDE, revision, null, null, null)); // faster than through Kafka
        }
        for (int revision = 1; revision <= 1000; revision++) {
            assertThat(driver.next()).contains("\"revision\":" + revision + "}");
        }
    }

    @Test
    void usersConnectedToDifferentCopiesBothGetTheStatus() throws Exception {
        long rider = IDS.incrementAndGet();
        long driver = IDS.incrementAndGet();
        Client onFirst = new Client("RIDER-" + rider, RIDER_APP, port).connected("/user/queue/ride-status");
        Client onSecond = new Client("DRIVER-" + driver, DRIVER_APP, secondPort()).connected("/user/queue/ride-status");
        kafka.send(RideStatusChanged.of(9L, rider, driver, BookingStatus.DRIVER_ASSIGNED, 2, null, null, null));
        for (Client client : List.of(onFirst, onSecond)) {
            assertThat(client.next()).contains("\"status\":\"DRIVER_ASSIGNED\"", "\"revision\":2");
            assertThat(client.frames.poll(300, TimeUnit.MILLISECONDS)).isNull(); // once, not once per copy
        }
    }

    @Test
    void aDriverHearsThatStaffGaveTheRideToSomeoneElse() throws Exception {
        long id = IDS.incrementAndGet();
        Client driver = driver(id, "/user/queue/ride-status");
        kafka.send(RideStatusChanged.of(9L, IDS.incrementAndGet(), null, BookingStatus.REQUESTED, 3, null, null, id));
        assertThat(driver.next()).contains("\"status\":\"REQUESTED\"");
    }

    @Test
    void bothSidesSeeThePayment() throws Exception {
        long rider = IDS.incrementAndGet();
        long driver = IDS.incrementAndGet();
        Client riderApp = new Client("RIDER-" + rider, RIDER_APP, port).connected("/user/queue/payment-status");
        Client driverApp = driver(driver, "/user/queue/payment-status");
        kafka.send(PaymentStatusChanged.of(9L, rider, driver, PaymentStatus.PAID, 25000, 0, CurrencyCode.INR));
        assertThat(riderApp.next()).contains("\"status\":\"PAID\"", "\"amountPaise\":25000");
        assertThat(driverApp.next()).contains("\"status\":\"PAID\"");
    }

    @Test
    void theRiderSeesTheirDriverMove() throws Exception {
        long rider = IDS.incrementAndGet();
        Client client = new Client("RIDER-" + rider, RIDER_APP, port).connected("/user/queue/driver-location");
        kafka.send(DriverLocationChanged.of(3L, 9L, rider, new GeoPoint(28.6, 77.2), Instant.now()));
        assertThat(client.next()).contains("\"latitude\":28.6");
    }

    @Test
    void answersAndPositionsGetTheDriverIdFromTheToken() throws Exception {
        long id = IDS.incrementAndGet();
        Client driver = driver(id);
        driver.sendJson("/app/rideResponse", "{\"response\":true,\"bookingId\":9,\"driverId\":4}");
        driver.sendJson("/app/rideResponse", "{\"response\":false,\"bookingId\":10}");
        driver.sendJson("/app/position", "{\"latitude\":28.6,\"longitude\":77.2,\"driverId\":4}");
        assertThat(sent.await(RideAnswered.class, e -> e.driverId() == id && e.bookingId() == 9).meta().type()).isEqualTo(Topics.RIDE_ACCEPTED);
        assertThat(sent.await(RideAnswered.class, e -> e.driverId() == id && e.bookingId() == 10).meta().type()).isEqualTo(Topics.RIDE_DECLINED);
        assertThat(sent.await(DriverPosition.class, e -> e.driverId() == id).position()).isEqualTo(new GeoPoint(28.6, 77.2));
    }

    @Test
    void anInvalidMessageIsReportedAndTheConnectionStaysOpen() throws Exception {
        long id = IDS.incrementAndGet();
        Client driver = driver(id, "/user/queue/errors");
        for (String bad : List.of("{\"latitude\":95,\"longitude\":77.2}", "{\"latitude\":28.6}", "{broken")) {
            driver.sendJson("/app/position", bad);
            assertThat(driver.next()).as(bad).startsWith("MESSAGE").contains("This message is not valid.");
        }
        driver.sendJson("/app/position", "{\"latitude\":28.6,\"longitude\":77.2}");
        assertThat(sent.await(DriverPosition.class, e -> e.driverId() == id)).isNotNull();
    }

    @Test
    void everythingElseIsRefused() throws Exception {
        for (String frame : List.of("SUBSCRIBE\nid:1\ndestination:/queue/ride-offers-user123", "SUBSCRIBE\nid:1\ndestination:/user/4/queue/ride-offers",
                "SUBSCRIBE\nid:1\ndestination:/**", "SUBSCRIBE\nid:1\ndestination:/user/queue/driver-location",
                "SEND\ndestination:/queue/ride-offers", "SEND\ndestination:/user/4/queue/ride-offers")) {
            Client driver = driver(3);
            driver.send(frame);
            assertThat(driver.next()).as(frame).startsWith("ERROR");
        }
        for (String frame : List.of("SUBSCRIBE\nid:1\ndestination:/user/queue/ride-offers", "SEND\ndestination:/app/position", "SEND\ndestination:/app/rideResponse")) {
            Client rider = new Client("RIDER-3", RIDER_APP, port).connected();
            rider.send(frame);
            assertThat(rider.next()).as(frame).startsWith("ERROR");
        }
    }

    @Test
    void closesWhenTheTokenExpires() throws Exception {
        tokenLife = Duration.ofSeconds(2);
        try {
            Client driver = driver(3);
            assertThat(driver.next()).isEqualTo("CLOSED 4401");
        } finally {
            tokenLife = Duration.ofMinutes(5);
        }
    }

    @Test
    void aChatOnlyReachesThePersonWhoIsChatting() throws Exception {
        long id = IDS.incrementAndGet();
        Client rider = new Client("RIDER-" + id, RIDER_APP, port).connected("/user/queue/support-chat");
        Client other = new Client("RIDER-" + IDS.incrementAndGet(), RIDER_APP, port).connected("/user/queue/support-chat");
        kafka.send(SupportChatChanged.draft(5L, id, "Your last ri"));
        kafka.send(SupportChatChanged.of(5L, id, "ASSISTANT", 9L, "ASSISTANT", "Your last ride cost ₹366."));
        assertThat(rider.next()).contains("Your last ri", "\"messageId\":null");
        assertThat(rider.next()).contains("\"messageId\":9", "₹366");
        assertThat(other.frames.poll(500, TimeUnit.MILLISECONDS)).isNull();
    }

    @Test
    void riderAndDriverSeeTheirMessagesAndANewDestination() throws Exception {
        long rider = IDS.incrementAndGet();
        long driver = IDS.incrementAndGet();
        Client riderApp = new Client("RIDER-" + rider, RIDER_APP, port).connected("/user/queue/ride-chat");
        Client driverApp = driver(driver, "/user/queue/ride-chat");
        Client other = driver(IDS.incrementAndGet(), "/user/queue/ride-chat");
        kafka.send(RideMessageSent.of(9L, rider, driver, 4L, App.RIDER, "At the gate"));
        assertThat(driverApp.next()).contains("At the gate", "\"sender\":\"RIDER\"", "\"messageId\":4");
        assertThat(riderApp.next()).contains("At the gate");
        assertThat(other.frames.poll(300, TimeUnit.MILLISECONDS)).isNull();
        Client status = driver(driver, "/user/queue/ride-status");
        kafka.send(RideUpdated.of(9L, rider, driver, BookingStatus.IN_RIDE, 7));
        assertThat(status.next()).contains("\"status\":\"IN_RIDE\"", "\"revision\":7");
    }
}
