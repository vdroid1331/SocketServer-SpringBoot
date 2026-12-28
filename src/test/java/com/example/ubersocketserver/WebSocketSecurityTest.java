package com.example.ubersocketserver;

import com.example.contracts.AssignDriverRequest;
import com.example.contracts.RideOffer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Tokens in these tests look like "DRIVER-3" (role and user ID). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class WebSocketSecurityTest {

    private static final String DRIVER_APP = "http://localhost:5174";

    @LocalServerPort
    private int port;
    @Autowired
    private RideController controller;
    @MockitoBean
    private JwtDecoder decoder;
    @MockitoBean
    private BookingClient bookingClient;
    private Instant expiresAt = Instant.now().plusSeconds(300);

    @BeforeEach
    void tokens() {
        when(decoder.decode(any())).thenAnswer(call -> {
            String[] parts = call.<String>getArgument(0).split("-");
            if (parts.length != 2) {
                throw new BadJwtException("bad");
            }
            return Jwt.withTokenValue(call.getArgument(0)).header("alg", "RS256").subject(parts[1]).claim("roles", List.of(parts[0]))
                    .issuedAt(expiresAt.minusSeconds(900)).expiresAt(expiresAt).build();
        });
    }

    private class Client implements WebSocket.Listener {
        final BlockingQueue<String> frames = new LinkedBlockingQueue<>();
        final WebSocket socket;

        Client(String token, String origin) {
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

        String next() throws InterruptedException {
            return frames.poll(5, TimeUnit.SECONDS);
        }

        Client connected() throws InterruptedException {
            assertThat(next()).startsWith("CONNECTED");
            return this;
        }

        @Override
        public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
            frames.add(data.toString());
            webSocket.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onClose(WebSocket webSocket, int status, String reason) {
            frames.add("CLOSED " + status);
            return null;
        }
    }

    @Test
    void needsATokenAndAKnownOrigin() {
        assertThatThrownBy(() -> new Client(null, DRIVER_APP)).hasRootCauseMessage("Unexpected HTTP response status code 401");
        assertThatThrownBy(() -> new Client("bad", DRIVER_APP)).hasRootCauseMessage("Unexpected HTTP response status code 401");
        assertThatThrownBy(() -> new Client("DRIVER-3", "https://evil.example")).hasRootCauseMessage("Unexpected HTTP response status code 403");
    }

    @Test
    @WithMockUser(roles = "SERVICE")
    void offersReachOnlyTheirDrivers() throws Exception {
        Client offered = new Client("DRIVER-3", DRIVER_APP).connected();
        Client other = new Client("DRIVER-4", DRIVER_APP).connected();
        for (Client client : List.of(offered, other)) {
            client.send("SUBSCRIBE\nid:1\ndestination:/user/queue/ride-offers");
        }
        Thread.sleep(500); // the broker does not confirm subscriptions
        controller.offerRide(new RideOffer(9L, 7L, List.of(3L)));
        assertThat(offered.next()).startsWith("MESSAGE").contains("{\"bookingId\":9}");
        assertThat(other.frames.poll(500, TimeUnit.MILLISECONDS)).isNull();
    }

    @Test
    void theDriverIdComesFromTheToken() throws Exception {
        new Client("DRIVER-3", DRIVER_APP).connected()
                .send("SEND\ndestination:/app/rideResponse\ncontent-type:application/json", "{\"response\":true,\"bookingId\":9,\"driverId\":4}");
        verify(bookingClient, timeout(3000)).assignDriver(9L, new AssignDriverRequest(3L));
    }

    @Test
    void everythingElseIsRefused() throws Exception {
        for (String frame : List.of("SUBSCRIBE\nid:1\ndestination:/queue/ride-offers-user123", "SUBSCRIBE\nid:1\ndestination:/user/4/queue/ride-offers",
                "SUBSCRIBE\nid:1\ndestination:/**", "SEND\ndestination:/queue/ride-offers", "SEND\ndestination:/user/4/queue/ride-offers")) {
            Client driver = new Client("DRIVER-3", DRIVER_APP).connected();
            driver.send(frame);
            assertThat(driver.next()).as(frame).startsWith("ERROR");
        }
        Client rider = new Client("RIDER-3", "http://localhost:5173").connected();
        rider.send("SUBSCRIBE\nid:1\ndestination:/user/queue/ride-offers");
        assertThat(rider.next()).startsWith("ERROR");
    }

    @Test
    void closesWhenTheTokenExpires() throws Exception {
        expiresAt = Instant.now().plusSeconds(2);
        assertThat(new Client("DRIVER-3", DRIVER_APP).connected().next()).isEqualTo("CLOSED 4401");
    }
}
