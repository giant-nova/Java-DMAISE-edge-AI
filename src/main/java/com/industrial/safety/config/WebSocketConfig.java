package com.industrial.safety.config;

import com.industrial.safety.security.JwtChannelInterceptor;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketTransportRegistration;

import java.util.List;

/**
 * WebSocket + STOMP configuration for real-time machine telemetry streaming.
 *
 * <h3>Connection Flow (Android → Server)</h3>
 * <ol>
 *   <li>Android client performs a WebSocket handshake at {@code /ws-telemetry}.</li>
 *   <li>STOMP CONNECT frame carries the JWT in the {@code Authorization} header,
 *       validated by {@link JwtChannelInterceptor} on the inbound channel.</li>
 *   <li>Client subscribes to a destination such as
 *       {@code /topic/machines/{machineId}/telemetry} to receive live telemetry.</li>
 *   <li>The server's {@code SimpMessagingTemplate} broadcasts updates whenever
 *       a new Kafka event is processed.</li>
 * </ol>
 *
 * <h3>STOMP Destination Namespace</h3>
 * <pre>
 *   /app/...         → messages routed to @MessageMapping controllers
 *   /topic/...       → pub-sub broadcast topics (all subscribed clients receive)
 *   /user/{id}/...   → point-to-point messages sent to a specific authenticated user
 * </pre>
 */
@Configuration
@EnableWebSocketMessageBroker
@RequiredArgsConstructor
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {

    /** Comma-separated list of allowed origins from application.yml. */
    @Value("${app.websocket.allowed-origins}")
    private List<String> allowedOrigins;

    @Value("${app.websocket.stomp-endpoint:/ws-telemetry}")
    private String stompEndpoint;

    @Value("${app.websocket.app-destination-prefix:/app}")
    private String appDestinationPrefix;

    @Value("${app.websocket.topic-prefix:/topic}")
    private String topicPrefix;

    @Value("${app.websocket.user-prefix:/user}")
    private String userPrefix;

    /** JWT interceptor validates the bearer token on every STOMP CONNECT. */
    private final JwtChannelInterceptor jwtChannelInterceptor;

    // -------------------------------------------------------------------------
    // STOMP Endpoint Registration
    // -------------------------------------------------------------------------

    /**
     * Registers the STOMP WebSocket endpoint.
     *
     * <p>SockJS fallback is intentionally omitted for the Android client because
     * native Android WebSocket libraries (OkHttp, Scarlet) speak raw WS natively.
     * Add {@code .withSockJS()} if you need browser compatibility.
     */
    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        registry
            .addEndpoint(stompEndpoint)
            .setAllowedOrigins(allowedOrigins.toArray(String[]::new));
        // SockJS fallback for web dashboards (optional):
        // .withSockJS();
    }

    // -------------------------------------------------------------------------
    // Message Broker Configuration
    // -------------------------------------------------------------------------

    /**
     * Configures the in-memory simple broker plus application routing prefixes.
     *
     * <p>For production with millions of concurrent connections, replace the simple
     * broker with a full-featured broker relay (RabbitMQ / ActiveMQ) via:
     * <pre>
     *   registry.enableStompBrokerRelay("/topic", "/queue")
     *           .setRelayHost("rabbitmq-host")
     *           .setRelayPort(61613);
     * </pre>
     */
    @Override
    public void configureMessageBroker(MessageBrokerRegistry registry) {
        // Simple in-memory broker for pub-sub topics and user queues
        registry.enableSimpleBroker(topicPrefix, userPrefix);

        // Messages sent to /app/... are routed to @MessageMapping methods
        registry.setApplicationDestinationPrefixes(appDestinationPrefix);

        // User-specific queue prefix (e.g., /user/john/queue/alerts)
        registry.setUserDestinationPrefix(userPrefix);
    }

    // -------------------------------------------------------------------------
    // Inbound Channel – JWT authentication
    // -------------------------------------------------------------------------

    /**
     * Registers the JWT interceptor on the inbound channel so that every STOMP
     * frame (CONNECT, SEND, SUBSCRIBE) is authenticated before processing.
     */
    @Override
    public void configureClientInboundChannel(ChannelRegistration registration) {
        registration.interceptors(jwtChannelInterceptor);
    }

    // -------------------------------------------------------------------------
    // Transport Settings
    // -------------------------------------------------------------------------

    /**
     * Tunes WebSocket transport limits for high-throughput telemetry payloads.
     * The defaults (64 KB message size, 512 KB send buffer) are often insufficient
     * when streaming aggregated telemetry frames from hundreds of machines.
     */
    @Override
    public void configureWebSocketTransport(WebSocketTransportRegistration registration) {
        registration
            .setMessageSizeLimit(128 * 1024)       // 128 KB per message
            .setSendBufferSizeLimit(1024 * 1024)    // 1 MB send buffer
            .setSendTimeLimit(20_000);               // 20-second send timeout
    }
}
