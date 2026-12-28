package com.example.ubersocketserver;

import com.example.websupport.Caller;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;

import java.util.Map;

/** Allows only the destinations listed here, each for one role. The token was already checked when the connection opened. */
class StompSecurity implements ChannelInterceptor {

    private static final Map<String, String> SUBSCRIBE = Map.of("/user/queue/ride-offers", "ROLE_DRIVER");
    private static final Map<String, String> SEND = Map.of("/app/rideResponse", "ROLE_DRIVER");

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor headers = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        StompCommand command = headers == null ? null : headers.getCommand();
        if (command == null) {
            return message; // heartbeat
        }
        boolean allowed = headers.getUser() instanceof Authentication user && switch (command) {
            case CONNECT, STOMP, UNSUBSCRIBE -> true;
            case SUBSCRIBE -> allows(SUBSCRIBE, headers.getDestination(), user);
            case SEND -> allows(SEND, headers.getDestination(), user);
            default -> false;
        };
        if (!allowed && command != StompCommand.DISCONNECT) {
            throw new AccessDeniedException("Not allowed: " + command + " " + headers.getDestination());
        }
        return message;
    }

    private static boolean allows(Map<String, String> rules, String destination, Authentication user) {
        String role = destination == null ? null : rules.get(destination);
        return role != null && Caller.of(user).has(role);
    }
}
