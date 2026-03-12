package com.awsmonitor.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.web.socket.config.annotation.*;

/**
 * STOMP over SockJS WebSocket configuration.
 *
 * <p>Topics:
 * <ul>
 *   <li>{@code /topic/metrics}   — live metric data points
 *   <li>{@code /topic/alerts}    — new / resolved alerts
 *   <li>{@code /topic/resources} — resource status changes
 * </ul>
 *
 * <p>Client endpoint: {@code ws://host/ws}
 * SockJS fallback for environments blocking WebSocket (proxies, some VPNs).
 */
@Configuration
@EnableWebSocketMessageBroker
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {

    @Override
    public void configureMessageBroker(MessageBrokerRegistry registry) {
        registry.enableSimpleBroker("/topic", "/queue");
        registry.setApplicationDestinationPrefixes("/app");
        registry.setUserDestinationPrefix("/user");
    }

    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        registry.addEndpoint("/ws")
                .setAllowedOriginPatterns("*")
                .withSockJS();
    }
}
