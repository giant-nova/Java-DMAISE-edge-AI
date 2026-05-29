package com.industrial.safety.agent;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.firebase.messaging.*;
import com.industrial.safety.config.AiConfig;
import com.industrial.safety.event.TelemetryEventPublisher;
import com.industrial.safety.model.dto.SafetyAlertDto;
import com.industrial.safety.model.dto.TelemetryEventDto;
import com.industrial.safety.model.entity.MachineTelemetry;
import com.industrial.safety.model.entity.MachineTelemetry.Severity;
import com.industrial.safety.model.entity.SafetyAlert;
import com.industrial.safety.repository.MachineTelemetryRepository;
import com.industrial.safety.repository.SafetyAlertRepository;
import com.industrial.safety.service.DeviceRegistrationService;
import dev.langchain4j.model.chat.ChatLanguageModel;
import dev.langchain4j.service.AiServices;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.observation.annotation.Observed;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.*;

/**
 * Autonomous AI Safety Agent Service.
 *
 * <p>This service is the core intelligence layer of the ecosystem. When
 * {@link #evaluateAndAct} is called with an anomalous telemetry reading, it:
 * <ol>
 *   <li>Constructs context from the sensor type and deviation magnitude.</li>
 *   <li>Invokes the {@link SafetyAgent} LangChain4j AI service, which queries
 *       the configured LLM (GPT-4o or Ollama) with a structured prompt.</li>
 *   <li>Parses the JSON response into a {@link SafetyAssessment} record.</li>
 *   <li>If the assessment mandates an alert:
 *       <ul>
 *         <li>Builds a {@link SafetyAlertDto} and publishes it to the Kafka alert pipeline.</li>
 *         <li>Dispatches an FCM push notification to all registered Android devices.</li>
 *         <li>Broadcasts the alert over WebSocket to the real-time dashboard.</li>
 *       </ul>
 *   </li>
 * </ol>
 *
 * <h3>Threading</h3>
 * Annotated with {@code @Async} so the calling thread (Kafka consumer virtual thread)
 * returns immediately. The AI invocation (which involves a network round-trip to the LLM)
 * runs on a separate virtual thread from Spring's {@code VirtualThreadTaskExecutor}.
 *
 * <h3>Observability</h3>
 * Each invocation is wrapped in a Micrometer Observation via {@code @Observed},
 * producing a timer metric {@code safety.agent.evaluation} with tags for machine ID
 * and outcome (alert_triggered / no_alert / error).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SafetyAgentService {

    private final ChatLanguageModel          chatLanguageModel;
    private final AiConfig                   aiConfig;
    private final FirebaseMessaging          firebaseMessaging;
    private final TelemetryEventPublisher    eventPublisher;
    private final ObjectMapper               objectMapper;
    private final MeterRegistry              meterRegistry;
    private final MachineTelemetryRepository telemetryRepository;
    private final SafetyAlertRepository     safetyAlertRepository;
    private final DeviceRegistrationService  deviceRegistrationService;

    @Value("${app.telemetry.anomaly-threshold.temperature-celsius:85.0}")
    private double temperatureThreshold;

    @Value("${app.telemetry.anomaly-threshold.vibration-rms-mm-s:12.5}")
    private double vibrationThreshold;

    @Value("${app.telemetry.anomaly-threshold.pressure-bar:200.0}")
    private double pressureThreshold;

    @Value("${app.telemetry.anomaly-threshold.current-amps:50.0}")
    private double currentThreshold;

    // =========================================================================
    // Public API
    // =========================================================================

    /**
     * Evaluates an anomalous telemetry reading using the LangChain4j AI agent
     * and autonomously decides whether to trigger a safety alert.
     *
     * @param telemetry the anomalous sensor reading to evaluate
     */
    @Async
    @Observed(
        name           = "safety.agent.evaluation",
        contextualName = "ai-safety-assessment",
        lowCardinalityKeyValues = {"component", "SafetyAgentService"}
    )
    public void evaluateAndAct(TelemetryEventDto telemetry) {
        log.info("SafetyAgent evaluating anomaly | machineId={} zone={}",
            telemetry.getMachineId(), telemetry.getZone());

        // ── Build the LangChain4j AI Service instance ───────────────────────
        SafetyAgent safetyAgent = AiServices.builder(SafetyAgent.class)
            .chatLanguageModel(chatLanguageModel)
            .chatMemory(aiConfig.createMemory(telemetry.getMachineId()))
            .build();

        // ── Determine which sensor type is anomalous ────────────────────────
        SensorContext ctx = determinePrimarySensorContext(telemetry);

        // ── Build historical context string ─────────────────────────────────
        String historicalContext = buildHistoricalContext(telemetry);

        String rawAssessment;
        try {
            // ── Invoke the LLM ──────────────────────────────────────────────
            rawAssessment = safetyAgent.evaluateAnomaly(
                telemetry.getMachineId(),
                telemetry.getZone() != null ? telemetry.getZone() : "Unknown",
                ctx.sensorType(),
                ctx.currentValue(),
                ctx.unit(),
                ctx.threshold(),
                telemetry.getRuntimeHours() != null ? telemetry.getRuntimeHours() : 0.0,
                historicalContext
            );

            log.debug("Raw AI assessment for machineId={}: {}", telemetry.getMachineId(), rawAssessment);

        } catch (Exception llmEx) {
            log.error("LLM invocation failed for machineId={}: {}", telemetry.getMachineId(), llmEx.getMessage(), llmEx);
            meterRegistry.counter("safety.agent.llm.error",
                "machineId", telemetry.getMachineId()).increment();
            return;
        }

        // ── Parse JSON response ─────────────────────────────────────────────
        SafetyAssessment assessment;
        try {
            assessment = objectMapper.readValue(rawAssessment, SafetyAssessment.class);
        } catch (JsonProcessingException parseEx) {
            log.error("Failed to parse AI assessment JSON for machineId={}: {}",
                telemetry.getMachineId(), rawAssessment, parseEx);
            meterRegistry.counter("safety.agent.parse.error",
                "machineId", telemetry.getMachineId()).increment();
            return;
        }

        log.info("SafetyAgent assessment | machineId={} severity={} triggerAlert={} confidence={}",
            telemetry.getMachineId(), assessment.severity(), assessment.triggerAlert(),
            assessment.confidenceScore());

        // ── Metrics ─────────────────────────────────────────────────────────
        meterRegistry.counter("safety.agent.assessments",
            "machineId", telemetry.getMachineId(),
            "severity",  assessment.severity(),
            "triggered", String.valueOf(assessment.triggerAlert())
        ).increment();

        // ── Act on the assessment ────────────────────────────────────────────
        if (assessment.triggerAlert()) {
            SafetyAlertDto alert = buildAlert(telemetry, assessment);
            
            // Persist safety alert to safety_alerts
            try {
                MachineTelemetry telemetryEntity = telemetry.getId() != null ?
                    telemetryRepository.findById(telemetry.getId()).orElse(null) : null;

                SafetyAlert safetyAlert = SafetyAlert.builder()
                    .id(alert.getAlertId())
                    .machineId(alert.getMachineId())
                    .machineName(alert.getMachineName())
                    .zone(alert.getZone())
                    .severity(alert.getSeverity())
                    .title(alert.getTitle())
                    .body(alert.getBody())
                    .recommendedAction(alert.getRecommendedAction())
                    .confidenceScore(alert.getConfidenceScore())
                    .alertGeneratedAt(alert.getAlertGeneratedAt())
                    .acknowledged(false)
                    .telemetry(telemetryEntity)
                    .build();

                safetyAlertRepository.save(safetyAlert);
                log.info("Safety alert persisted to DB | alertId={}", alert.getAlertId());
            } catch (Exception ex) {
                log.error("Failed to persist safety alert for machineId={}: {}", telemetry.getMachineId(), ex.getMessage(), ex);
            }

            dispatchFcmNotification(alert);
            eventPublisher.publishAlert(alert);
            log.info("Safety alert dispatched | alertId={} machineId={} severity={}",
                alert.getAlertId(), alert.getMachineId(), alert.getSeverity());
        }
    }

    // =========================================================================
    // Private – FCM Dispatch
    // =========================================================================

    /**
     * Sends a high-priority FCM data + notification message to all registered
     * Android devices for the affected zone.
     *
     * <p>Uses {@link MulticastMessage} to batch-send to up to 500 tokens in a
     * single API call. For production, persist device tokens in the DB and query
     * by zone / operator assignment.
     */
    private void dispatchFcmNotification(SafetyAlertDto alert) {
        if (alert.getFcmTokens() == null || alert.getFcmTokens().isEmpty()) {
            log.warn("No FCM tokens registered for machineId={} – skipping push notification",
                alert.getMachineId());
            return;
        }

        try {
            MulticastMessage message = MulticastMessage.builder()
                // Android-specific high-priority push config
                .setAndroidConfig(AndroidConfig.builder()
                    .setPriority(AndroidConfig.Priority.HIGH)
                    .setNotification(AndroidNotification.builder()
                        .setTitle(alert.getTitle())
                        .setBody(alert.getBody())
                        .setIcon("ic_safety_alert")
                        .setColor(severityToColor(alert.getSeverity()))
                        .setSound("safety_alarm")
                        .setChannelId("SAFETY_ALERTS")
                        .build())
                    .build())
                // Custom data payload for the Android app to deep-link into the detail screen
                .putData("alertId",           String.valueOf(alert.getAlertId()))
                .putData("machineId",         alert.getMachineId())
                .putData("zone",              alert.getZone() != null ? alert.getZone() : "")
                .putData("severity",          String.valueOf(alert.getSeverity()))
                .putData("recommendedAction", alert.getRecommendedAction() != null ? alert.getRecommendedAction() : "")
                .addAllTokens(alert.getFcmTokens())
                .build();

            BatchResponse response = firebaseMessaging.sendEachForMulticast(message);

            log.info("FCM multicast result | successCount={} failureCount={} alertId={}",
                response.getSuccessCount(), response.getFailureCount(), alert.getAlertId());

            // Log individual failures for dead-token cleanup
            if (response.getFailureCount() > 0) {
                response.getResponses().forEach(r -> {
                    if (!r.isSuccessful()) {
                        log.warn("FCM delivery failed | messageId={} errorCode={}",
                            r.getMessageId(),
                            r.getException() != null ? r.getException().getMessagingErrorCode() : "unknown");
                    }
                });
            }

        } catch (FirebaseMessagingException fcmEx) {
            log.error("FCM dispatch error for alertId={}: {}", alert.getAlertId(), fcmEx.getMessage(), fcmEx);
            meterRegistry.counter("safety.fcm.error",
                "machineId", alert.getMachineId(),
                "errorCode", fcmEx.getMessagingErrorCode() != null
                    ? fcmEx.getMessagingErrorCode().name() : "unknown"
            ).increment();
        }
    }

    // =========================================================================
    // Private – Builder Helpers
    // =========================================================================

    private SafetyAlertDto buildAlert(TelemetryEventDto telemetry, SafetyAssessment assessment) {
        List<String> fcmTokens = List.of();
        if (telemetry.getZone() != null && !telemetry.getZone().isBlank()) {
            fcmTokens = deviceRegistrationService.getActiveFcmTokensByZone(telemetry.getZone());
        }

        return SafetyAlertDto.builder()
            .alertId(UUID.randomUUID())
            .machineId(telemetry.getMachineId())
            .machineName(telemetry.getMachineName())
            .zone(telemetry.getZone())
            .severity(parseSeverity(assessment.severity()))
            .title(assessment.anomalyTitle())
            .body(assessment.anomalyDescription())
            .recommendedAction(assessment.recommendedAction())
            .triggeringReading(telemetry)
            .confidenceScore(assessment.confidenceScore())
            .alertGeneratedAt(Instant.now())
            .fcmTokens(fcmTokens)
            .build();
    }

    /**
     * Determines the primary anomalous sensor from the telemetry reading.
     * Priority order: Temperature → Vibration → Pressure → Current.
     */
    private SensorContext determinePrimarySensorContext(TelemetryEventDto t) {
        if (t.getTemperatureCelsius() != null && t.getTemperatureCelsius() > temperatureThreshold) {
            return new SensorContext("TEMPERATURE", t.getTemperatureCelsius(), "°C", temperatureThreshold);
        }
        if (t.getVibrationRmsMmS() != null && t.getVibrationRmsMmS() > vibrationThreshold) {
            return new SensorContext("VIBRATION", t.getVibrationRmsMmS(), "mm/s", vibrationThreshold);
        }
        if (t.getPressureBar() != null && t.getPressureBar() > pressureThreshold) {
            return new SensorContext("PRESSURE", t.getPressureBar(), "bar", pressureThreshold);
        }
        if (t.getCurrentAmps() != null && t.getCurrentAmps() > currentThreshold) {
            return new SensorContext("CURRENT", t.getCurrentAmps(), "A", currentThreshold);
        }
        // Default fallback – should not reach here if called only for anomalies
        return new SensorContext("COMPOSITE", 0.0, "N/A", 0.0);
    }

    private String buildHistoricalContext(TelemetryEventDto telemetry) {
        Instant since = Instant.now().minus(java.time.Duration.ofHours(24));
        List<?> recentAnomalies = telemetryRepository.findAnomaliesByMachineAndTimeRange(
            telemetry.getMachineId(), since, Instant.now()
        );
        int anomalyCount = recentAnomalies.size();

        return String.format(
            "Machine has been running for %.1f hours since last maintenance. " +
            "In the past 24 hours, this machine has experienced %d anomaly event(s).",
            telemetry.getRuntimeHours() != null ? telemetry.getRuntimeHours() : 0.0,
            anomalyCount
        );
    }

    private Severity parseSeverity(String rawSeverity) {
        try {
            return Severity.valueOf(rawSeverity.toUpperCase());
        } catch (IllegalArgumentException e) {
            return Severity.MEDIUM;
        }
    }

    private String severityToColor(Severity severity) {
        return switch (severity) {
            case CRITICAL -> "#FF0000";
            case HIGH     -> "#FF6600";
            case MEDIUM   -> "#FFAA00";
            case LOW      -> "#FFD700";
            default       -> "#AAAAAA";
        };
    }

    // =========================================================================
    // Inner Records
    // =========================================================================

    /**
     * Captures the primary anomalous sensor's metadata for passing to the LLM prompt.
     */
    private record SensorContext(
        String sensorType,
        double currentValue,
        String unit,
        double threshold
    ) {}

    /**
     * Strongly-typed deserialization target for the LLM's JSON response.
     * Field names exactly match the JSON keys defined in {@link SafetyAgent}'s system prompt.
     */
    public record SafetyAssessment(
        boolean triggerAlert,
        String  severity,
        String  anomalyTitle,
        String  anomalyDescription,
        String  recommendedAction,
        String  estimatedTimeToFailure,
        Double  confidenceScore
    ) {}
}
