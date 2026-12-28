package com.example.ubersocketserver;

import com.example.contracts.AssignDriverRequest;
import com.example.contracts.RideOffer;
import com.example.websupport.ServiceUnavailableException;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.HttpClientErrorException;

import java.security.Principal;

@RestController
@RequestMapping("/api/socket")
public class RideController {

    private static final Logger log = LoggerFactory.getLogger(RideController.class);

    private final SimpMessagingTemplate messaging;
    private final BookingClient bookingClient;
    private final KafkaTemplate<String, String> kafka;

    public RideController(SimpMessagingTemplate messaging, BookingClient bookingClient, KafkaTemplate<String, String> kafka) {
        this.messaging = messaging;
        this.bookingClient = bookingClient;
        this.kafka = kafka;
    }

    /** Goes only to the drivers in the offer. */
    @PostMapping("/newride")
    @PreAuthorize("hasRole('SERVICE')")
    public void offerRide(@Valid @RequestBody RideOffer offer) {
        for (Long driverId : offer.driverIds()) {
            messaging.convertAndSendToUser(driverId.toString(), "/queue/ride-offers", new RideOfferMessage(offer.bookingId()));
        }
    }

    @MessageMapping("/rideResponse")
    public void rideResponse(Principal driver, @Payload RideResponse answer) {
        Long driverId = Long.valueOf(driver.getName()); // from the token
        if (!Boolean.TRUE.equals(answer.response())) {
            log.info("Driver {} declined booking {}", driverId, answer.bookingId());
            return;
        }
        try {
            bookingClient.assignDriver(answer.bookingId(), new AssignDriverRequest(driverId));
            log.info("Driver {} got booking {}", driverId, answer.bookingId());
            kafka.send(SampleTopic.NAME, "Booking " + answer.bookingId() + " accepted");
        } catch (HttpClientErrorException | ServiceUnavailableException ex) {
            log.warn("Driver {} did not get booking {}: {}", driverId, answer.bookingId(), ex.getMessage());
        }
    }
}
