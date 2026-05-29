package com.industrial.safety.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.industrial.safety.model.dto.TelemetryEventDto;
import com.industrial.safety.service.TelemetryProcessingService;
import io.micrometer.observation.annotation.Observed;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;

/**
 * Dual-protocol controller providing:
 * <ul>
 *   <li><b>REST API</b> – HTTP POST endpoint for non-Kafka telemetry ingestion
 *       (e.g., REST-capable IoT gateways, manual testing, Postman).</li>
 *   <li><b>WebSocket / STOMP</b> – {@code @MessageMapping} handlers for messages
 *       sent from the Android app over the STOMP channel.</li>
 * </ul>
 *
 * <h3>WebSocket Destination Map</h3>
 * <pre>
 *   Client → Server (send):    /app/telemetry/ingest
 *   Server → Client (receive): /topic/machines/{machineId}/telemetry
 *   Server → Client (alerts):  /topic/alerts
 * </pre>
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/telemetry")
@RequiredArgsConstructor
public class TelemetryController {

    private final TelemetryProcessingService telemetryProcessingService;
    private final SimpMessagingTemplate      messagingTemplate;
    private final StringRedisTemplate          redisTemplate;
    private final ObjectMapper                 objectMapper;

    // =========================================================================
    // REST Endpoints
    // =========================================================================

    /**
     * Accepts a single telemetry event via HTTP POST.
     * Primarily for REST-capable IoT gateways and integration testing.
     *
     * <p>Requires a valid JWT in the {@code Authorization: Bearer <token>} header.
     *
     * @param event the inbound telemetry payload
     * @return 202 Accepted (fire-and-forget processing)
     */
    @PostMapping(
        path     = "/ingest",
        consumes = MediaType.APPLICATION_JSON_VALUE
    )
    @PreAuthorize("hasRole('OPERATOR') or hasRole('GATEWAY')")
    @Observed(name = "telemetry.rest.ingest", contextualName = "rest-telemetry-ingestion")
    public ResponseEntity<Void> ingestTelemetry(@Valid @RequestBody TelemetryEventDto event) {
        log.debug("REST telemetry ingest | machineId={}", event.getMachineId());
        telemetryProcessingService.process(event);
        return ResponseEntity.accepted().build();
    }

    /**
     * Accepts a telemetry batch via HTTP POST (for high-throughput gateways
     * that buffer and batch-send readings).
     *
     * @param events list of telemetry events (max 500 per batch)
     * @return 202 Accepted
     */
    @PostMapping(
        path     = "/ingest/batch",
        consumes = MediaType.APPLICATION_JSON_VALUE
    )
    @PreAuthorize("hasRole('GATEWAY')")
    @Observed(name = "telemetry.rest.batch.ingest", contextualName = "rest-batch-ingestion")
    public ResponseEntity<Void> ingestBatch(
        @Valid @RequestBody java.util.List<TelemetryEventDto> events
    ) {
        log.info("REST batch ingest | count={}", events.size());
        events.forEach(telemetryProcessingService::process);
        return ResponseEntity.accepted().build();
    }

    // =========================================================================
    // WebSocket / STOMP Message Handlers
    // =========================================================================

    /**
     * Handles telemetry events sent by the Android client over STOMP to {@code /app/telemetry/ingest}.
     *
     * <p>The {@code Principal} parameter is automatically populated by Spring from the
     * authenticated STOMP session established during the CONNECT phase by {@link JwtChannelInterceptor}.
     *
     * @param event     the inbound telemetry payload
     * @param principal the authenticated WebSocket session principal
     */
    @MessageMapping("/telemetry/ingest")
    @Observed(name = "telemetry.ws.ingest", contextualName = "ws-telemetry-ingestion")
    public void handleWebSocketTelemetry(
        @Payload @Valid TelemetryEventDto event,
        Principal principal
    ) {
        log.debug("WS telemetry ingest | machineId={} user={}",
            event.getMachineId(), principal != null ? principal.getName() : "anonymous");
        telemetryProcessingService.process(event);
    }

    /**
     * Handles a "subscribe to machine" command from the Android app.
     * The client sends {@code /app/machines/{machineId}/subscribe} and
     * the server responds by sending the latest snapshot to
     * {@code /user/{sessionId}/queue/machines/{machineId}/snapshot}.
     *
     * @param machineId machine to subscribe to
     * @param principal authenticated session principal
     */
    @MessageMapping("/machines/{machineId}/subscribe")
    public void subscribeMachine(
        @org.springframework.messaging.handler.annotation.DestinationVariable String machineId,
        Principal principal
    ) {
        if (principal == null) return;
        log.info("Machine subscription | machineId={} user={}", machineId, principal.getName());
        
        String key = "machine:snapshot:" + machineId;
        String json = redisTemplate.opsForValue().get(key);
        
        if (json != null) {
            try {
                TelemetryEventDto snapshot = objectMapper.readValue(json, TelemetryEventDto.class);
                messagingTemplate.convertAndSendToUser(
                    principal.getName(),
                    "/queue/machines/" + machineId + "/snapshot",
                    snapshot
                );
                log.debug("Sent machine snapshot to user={} | machineId={}", principal.getName(), machineId);
            } catch (Exception e) {
                log.error("Failed to parse cached snapshot for machineId={}: {}", machineId, e.getMessage());
                // Fallback to error message
                messagingTemplate.convertAndSendToUser(
                    principal.getName(),
                    "/queue/machines/" + machineId + "/snapshot",
                    "Error parsing snapshot for machine: " + machineId
                );
            }
        } else {
            messagingTemplate.convertAndSendToUser(
                principal.getName(),
                "/queue/machines/" + machineId + "/snapshot",
                "No snapshot available for machine: " + machineId
            );
        }
    }
}
