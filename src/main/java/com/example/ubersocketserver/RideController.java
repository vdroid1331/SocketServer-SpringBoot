package com.example.ubersocketserver;

import com.example.contracts.DriverPosition;
import com.example.contracts.GeoPoint;
import com.example.contracts.RideAnswered;
import com.example.kafkasupport.EventSender;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.converter.MessageConversionException;
import org.springframework.messaging.handler.annotation.MessageExceptionHandler;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.messaging.handler.annotation.support.MethodArgumentNotValidException;
import org.springframework.messaging.simp.annotation.SendToUser;
import org.springframework.stereotype.Controller;

import java.security.Principal;
import java.util.Map;

/** Messages from drivers. The driver's ID always comes from the token. */
@Controller
class RideController {

    private static final Logger log = LoggerFactory.getLogger(RideController.class);

    private final EventSender events;

    RideController(EventSender events) {
        this.events = events;
    }

    /** Booking decides who gets the ride and answers with a ride status or a closed offer. */
    @MessageMapping("/rideResponse")
    void rideResponse(Principal driver, @Valid @Payload RideResponse answer) {
        events.send(RideAnswered.of(answer.response(), answer.bookingId(), Long.valueOf(driver.getName())));
    }

    @MessageMapping("/position")
    void position(Principal driver, @Valid @Payload GeoPoint position) {
        events.sendAndForget(DriverPosition.of(Long.valueOf(driver.getName()), position));
    }

    @MessageExceptionHandler
    @SendToUser(destinations = "/queue/errors", broadcast = false)
    Map<String, String> failed(Exception ex) {
        if (ex instanceof MethodArgumentNotValidException || ex instanceof MessageConversionException) {
            return Map.of("detail", "This message is not valid.");
        }
        log.error("A driver's message could not be handled", ex);
        return Map.of("detail", "Please try again.");
    }
}
