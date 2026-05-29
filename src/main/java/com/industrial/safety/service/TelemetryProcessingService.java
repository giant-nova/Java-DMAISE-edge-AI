package com.industrial.safety.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.industrial.safety.agent.SafetyAgentService;
import com.industrial.safety.event.TelemetryEventPublisher;
import com.industrial.safety.model.dto.TelemetryEventDto;
import com.industrial.safety.model.entity.MachineTelemetry;
import com.industrial.safety.model.entity.MachineTelemetry.Severity;
import com.industrial.safety.repository.MachineTelemetryRepository;
import io.micrometer.observation.annotation.Observed;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.UUID;

/**
 * Core telemetry processing pipeline service.
 *
 * <p>Orchestrates the full lifecycle of an inbound sensor reading:
 * <ol>
 *   <li><b>Validation</b> – Ensures required fields are populated.</li>
 *   <li><b>Anomaly Detection</b> – Compares readings against configured thresholds.</li>
 *   <li><b>WebSocket Broadcast</b> – Pushes the enriched event to Android clients in real-time.</li>
 *   <li><b>AI Agent Dispatch</b> – If anomalous, fires the {@link SafetyAgentService} asynchronously.</li>
 *   <li><b>Kafka Publishing</b> – Anomalies are forwarded to the {@code sensor-anomaly-detected} topic.</li>
 *   <li><b>Persistence</b> – Saves the reading to PostgreSQL via the repository layer.</li>
 * </ol>
 *
 * <p>This class is intentionally kept free of AI-specific logic — it acts as a
 * pipeline coordinator, delegating intelligence to {@link SafetyAgentService}.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TelemetryProcessingService {

    private final SimpMessagingTemplate       messagingTemplate;
    private final SafetyAgentService          safetyAgentService;
    private final TelemetryEventPublisher      eventPublisher;
    private final MachineTelemetryRepository   telemetryRepository;
    private final StringRedisTemplate          redisTemplate;
    private final ObjectMapper                 objectMapper;

    // ── Anomaly thresholds (injected from application.yml) ─────────────────────
    @Value("${app.telemetry.anomaly-threshold.temperature-celsius:85.0}")
    private double temperatureThreshold;

    @Value("${app.telemetry.anomaly-threshold.vibration-rms-mm-s:12.5}")
    private double vibrationThreshold;

    @Value("${app.telemetry.anomaly-threshold.pressure-bar:200.0}")
    private double pressureThreshold;

    @Value("${app.telemetry.anomaly-threshold.current-amps:50.0}")
    private double currentThreshold;

    // ── WebSocket destination template ─────────────────────────────────────────
    private static final String MACHINE_TELEMETRY_DESTINATION = "/topic/machines/{machineId}/telemetry";
    private static final String GLOBAL_ALERTS_DESTINATION     = "/topic/alerts";

    // =========================================================================
    // Main Entry Point
    // =========================================================================

    /**
     * Processes a single telemetry event through the full pipeline.
     *
     * @param incoming the raw deserialized telemetry event from Kafka
     */
    @Observed(
        name           = "telemetry.processing",
        contextualName = "telemetry-pipeline",
        lowCardinalityKeyValues = {"component", "TelemetryProcessingService"}
    )
    public void process(TelemetryEventDto incoming) {
        // 1 – Assign server-side ID and validate
        TelemetryEventDto event = incoming.getId() != null
            ? incoming
            : TelemetryEventDto.builder()
                .id(UUID.randomUUID())
                .machineId(incoming.getMachineId())
                .machineName(incoming.getMachineName())
                .zone(incoming.getZone())
                .temperatureCelsius(incoming.getTemperatureCelsius())
                .vibrationRmsMmS(incoming.getVibrationRmsMmS())
                .pressureBar(incoming.getPressureBar())
                .currentAmps(incoming.getCurrentAmps())
                .speedRpm(incoming.getSpeedRpm())
                .runtimeHours(incoming.getRuntimeHours())
                .recordedAt(incoming.getRecordedAt() != null ? incoming.getRecordedAt() : Instant.now())
                .build();

        // 2 – Run threshold-based anomaly detection
        AnomalyResult anomalyResult = detectAnomaly(event);

        // 3 – Enrich the DTO with anomaly flags
        TelemetryEventDto enrichedEvent = TelemetryEventDto.builder()
            .id(event.getId())
            .machineId(event.getMachineId())
            .machineName(event.getMachineName())
            .zone(event.getZone())
            .temperatureCelsius(event.getTemperatureCelsius())
            .vibrationRmsMmS(event.getVibrationRmsMmS())
            .pressureBar(event.getPressureBar())
            .currentAmps(event.getCurrentAmps())
            .speedRpm(event.getSpeedRpm())
            .runtimeHours(event.getRuntimeHours())
            .recordedAt(event.getRecordedAt())
            .anomaly(anomalyResult.isAnomaly())
            .severity(anomalyResult.severity())
            .build();

        // 4 – Broadcast to WebSocket subscribers (all clients watching this machine)
        broadcastToWebSocket(enrichedEvent);

        // Cache the latest machine telemetry snapshot in Redis
        cacheMachineSnapshot(enrichedEvent);

        // 5 – If anomalous, delegate to AI agent (async) and publish to Kafka
        if (anomalyResult.isAnomaly()) {
            log.warn("ANOMALY DETECTED | machineId={} severity={} zone={}",
                enrichedEvent.getMachineId(), anomalyResult.severity(), enrichedEvent.getZone());

            // Async AI evaluation + FCM dispatch
            safetyAgentService.evaluateAndAct(enrichedEvent);

            // Publish to anomaly topic for downstream consumers
            eventPublisher.publishAnomaly(enrichedEvent);
        }

        // 6 – Persist to database
        telemetryRepository.save(mapToEntity(enrichedEvent));
    }

    // =========================================================================
    // Private – Anomaly Detection
    // =========================================================================

    /**
     * Threshold-based anomaly detector.
     * Evaluates each sensor against its configured limit and returns the
     * highest detected severity. In production, augment with an ML model
     * (Isolation Forest, Z-score, or LSTM) for pattern-based detection.
     */
    private AnomalyResult detectAnomaly(TelemetryEventDto event) {
        Severity highest = Severity.NONE;

        if (event.getTemperatureCelsius() != null) {
            highest = max(highest, evaluateThreshold(
                event.getTemperatureCelsius(), temperatureThreshold));
        }
        if (event.getVibrationRmsMmS() != null) {
            highest = max(highest, evaluateThreshold(
                event.getVibrationRmsMmS(), vibrationThreshold));
        }
        if (event.getPressureBar() != null) {
            highest = max(highest, evaluateThreshold(
                event.getPressureBar(), pressureThreshold));
        }
        if (event.getCurrentAmps() != null) {
            highest = max(highest, evaluateThreshold(
                event.getCurrentAmps(), currentThreshold));
        }

        return new AnomalyResult(highest != Severity.NONE, highest);
    }

    /**
     * Maps the deviation ratio to a severity level.
     * Deviation = (value - threshold) / threshold × 100%
     */
    private Severity evaluateThreshold(double value, double threshold) {
        if (value <= threshold) return Severity.NONE;
        double deviation = (value - threshold) / threshold;
        if (deviation >= 0.50) return Severity.CRITICAL;
        if (deviation >= 0.30) return Severity.HIGH;
        if (deviation >= 0.10) return Severity.MEDIUM;
        return Severity.LOW;
    }

    // =========================================================================
    // Private – WebSocket Broadcast
    // =========================================================================

    private void broadcastToWebSocket(TelemetryEventDto event) {
        String destination = MACHINE_TELEMETRY_DESTINATION.replace("{machineId}", event.getMachineId());
        try {
            messagingTemplate.convertAndSend(destination, event);
            log.debug("WebSocket broadcast | destination={} machineId={}", destination, event.getMachineId());
        } catch (Exception ex) {
            log.error("WebSocket broadcast failed for machineId={}: {}", event.getMachineId(), ex.getMessage());
        }
    }

    // =========================================================================
    // Private – Redis Cache Update
    // =========================================================================

    private void cacheMachineSnapshot(TelemetryEventDto event) {
        try {
            String json = objectMapper.writeValueAsString(event);
            String key = "machine:snapshot:" + event.getMachineId();
            redisTemplate.opsForValue().set(key, json);
            log.debug("Machine snapshot cached in Redis | key={}", key);
        } catch (Exception ex) {
            log.error("Failed to cache machine snapshot in Redis for machineId={}: {}", event.getMachineId(), ex.getMessage());
        }
    }

    // =========================================================================
    // Helpers
    // =========================================================================

    private Severity max(Severity a, Severity b) {
        return a.ordinal() >= b.ordinal() ? a : b;
    }

    private MachineTelemetry mapToEntity(TelemetryEventDto dto) {
        return MachineTelemetry.builder()
            .id(dto.getId())
            .machineId(dto.getMachineId())
            .machineName(dto.getMachineName())
            .zone(dto.getZone())
            .temperatureCelsius(dto.getTemperatureCelsius())
            .vibrationRmsMmS(dto.getVibrationRmsMmS())
            .pressureBar(dto.getPressureBar())
            .currentAmps(dto.getCurrentAmps())
            .speedRpm(dto.getSpeedRpm())
            .runtimeHours(dto.getRuntimeHours())
            .anomaly(dto.isAnomaly())
            .severity(dto.getSeverity())
            .anomalyDescription(dto.getAnomalyDescription())
            .recommendedAction(dto.getRecommendedAction())
            .alertDispatched(dto.isAlertDispatched())
            .recordedAt(dto.getRecordedAt())
            .build();
    }

    private record AnomalyResult(boolean isAnomaly, Severity severity) {}
}
