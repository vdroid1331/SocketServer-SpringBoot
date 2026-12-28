package com.example.ubersocketserver;

import com.example.contracts.AssignDriverRequest;
import com.example.contracts.RideOffer;
import com.example.websupport.ServiceUnavailableException;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.messaging.handler.annotation.DestinationVariable;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.HttpClientErrorException;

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

    /** Goes to every connected driver for now. Plan task 2.3 sends it only to the drivers in the offer. */
    @PostMapping("/newride")
    public void offerRide(@Valid @RequestBody RideOffer offer) {
        messaging.convertAndSend("/topic/rideRequest", offer);
    }

    @MessageMapping("/rideResponse/{driverId}")
    public void rideResponse(@DestinationVariable Long driverId, @Payload RideResponse answer) {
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
