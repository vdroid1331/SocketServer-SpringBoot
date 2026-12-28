package com.example.ubersocketserver;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketTransportRegistration;
import org.springframework.web.socket.handler.WebSocketHandlerDecorator;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

@Configuration
@EnableWebSocketMessageBroker
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {

    /** Tells the app to refresh its token and connect again. */
    static final CloseStatus TOKEN_EXPIRED = new CloseStatus(4401, "Token expired");

    private final String[] allowedOrigins;

    WebSocketConfig(@Value("${allowed-origins}") String[] allowedOrigins) {
        this.allowedOrigins = allowedOrigins;
    }

    @Override
    public void configureMessageBroker(MessageBrokerRegistry registry) {
        registry.enableSimpleBroker("/queue");
        registry.setApplicationDestinationPrefixes("/app");
        // Otherwise "offer closed" could overtake the offer itself
        registry.setPreservePublishOrder(true);
    }

    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        registry.addEndpoint("/ws").setAllowedOrigins(allowedOrigins);
    }

    @Override
    public void configureClientInboundChannel(ChannelRegistration registration) {
        registration.interceptors(new StompSecurity());
    }

    @Override
    public void configureWebSocketTransport(WebSocketTransportRegistration registry) {
        registry.addDecoratorFactory(CloseWhenTokenExpires::new);
    }

    private static class CloseWhenTokenExpires extends WebSocketHandlerDecorator {

        CloseWhenTokenExpires(WebSocketHandler delegate) {
            super(delegate);
        }

        @Override
        public void afterConnectionEstablished(WebSocketSession session) throws Exception {
            if (!(session.getPrincipal() instanceof JwtAuthenticationToken caller) || caller.getToken().getExpiresAt() == null) {
                session.close(CloseStatus.POLICY_VIOLATION);
                return;
            }
            super.afterConnectionEstablished(session);
            long left = Math.max(0, Duration.between(Instant.now(), caller.getToken().getExpiresAt()).toMillis());
            CompletableFuture.delayedExecutor(left, TimeUnit.MILLISECONDS).execute(() -> {
                try {
                    session.close(TOKEN_EXPIRED);
                } catch (IOException ex) {
                    // already gone
                }
            });
        }
    }
}
