package com.example.ubersocketserver;

import com.example.contracts.DriverLocationChanged;
import com.example.contracts.PaymentStatusChanged;
import com.example.contracts.RideMessageSent;
import com.example.contracts.RideOffersChanged;
import com.example.contracts.RideStatusChanged;
import com.example.contracts.RideUpdated;
import com.example.contracts.SupportChatChanged;
import com.example.contracts.Topics;
import org.springframework.context.annotation.Bean;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;
import org.springframework.util.backoff.FixedBackOff;

/** Passes events on to the users they are about, if they are connected to this copy of the service. */
@Component
class LiveUpdates {

    private final SimpMessagingTemplate messaging;

    LiveUpdates(SimpMessagingTemplate messaging) {
        this.messaging = messaging;
    }

    @KafkaListener(topics = Topics.RIDE_OFFERS)
    void onOffers(RideOffersChanged event) {
        RideOfferMessage message = new RideOfferMessage(event.bookingId(), event.open(), event.pickup(), event.destination(), event.farePaise(), event.expiresAt(), event.details());
        event.driverIds().forEach(driverId -> send(driverId, "/queue/ride-offers", message));
    }

    @KafkaListener(topics = Topics.RIDE_STATUS)
    void onStatus(RideStatusChanged event) {
        RideStatusMessage message = new RideStatusMessage(event.bookingId(), event.status(), event.driverId(), event.revision());
        send(event.riderId(), "/queue/ride-status", message);
        if (event.driverId() != null) {
            send(event.driverId(), "/queue/ride-status", message);
        }
        if (event.previousDriverId() != null) {
            send(event.previousDriverId(), "/queue/ride-status", message);
        }
    }

    /** A new destination, a stop that was reached, or a pool with someone else in it. The apps load the ride again, as after any change. */
    @KafkaListener(topics = Topics.RIDE_UPDATED)
    void onUpdate(RideUpdated event) {
        RideStatusMessage message = new RideStatusMessage(event.bookingId(), event.status(), event.driverId(), event.revision());
        send(event.riderId(), "/queue/ride-status", message);
        if (event.driverId() != null) {
            send(event.driverId(), "/queue/ride-status", message);
        }
    }

    /** Also to the one who wrote it, who may have the app open twice. */
    @KafkaListener(topics = Topics.RIDE_CHAT)
    void onRideMessage(RideMessageSent event) {
        RideChatMessage message = new RideChatMessage(event.bookingId(), event.messageId(), event.sender(), event.body(), event.meta().occurredAt());
        send(event.riderId(), "/queue/ride-chat", message);
        send(event.driverId(), "/queue/ride-chat", message);
    }

    @KafkaListener(topics = Topics.DRIVER_LOCATION)
    void onDriverLocation(DriverLocationChanged event) {
        send(event.riderId(), "/queue/driver-location", new DriverLocationMessage(event.bookingId(), event.position(), event.meta().occurredAt(), event.arrivesAt()));
    }

    @KafkaListener(topics = Topics.PAYMENT_STATUS)
    void onPaymentStatus(PaymentStatusChanged event) {
        PaymentStatusMessage message = new PaymentStatusMessage(event.bookingId(), event.status(), event.amountPaise(), event.refundedPaise(), event.currency());
        send(event.riderId(), "/queue/payment-status", message);
        send(event.driverId(), "/queue/payment-status", message);
    }

    /** Also sends the assistant's answer while it is being written. */
    @KafkaListener(topics = Topics.SUPPORT_CHAT)
    void onSupportChat(SupportChatChanged event) {
        send(event.userId(), "/queue/support-chat", new SupportChatMessage(event.conversationId(), event.status(), event.messageId(), event.sender(), event.body(), event.meta().occurredAt()));
    }

    private void send(Long userId, String destination, Object message) {
        messaging.convertAndSendToUser(userId.toString(), destination, message);
    }

    /** No dead-letter topic: a live update is worthless later, and every copy would add its own. */
    @Bean
    static CommonErrorHandler skipBrokenMessages() {
        return new DefaultErrorHandler(new FixedBackOff(0, 0));
    }
}
