package com.industrial.safety.event;

import com.industrial.safety.model.dto.TelemetryEventDto;
import com.industrial.safety.model.dto.SafetyAlertDto;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cloud.stream.function.StreamBridge;
import org.springframework.stereotype.Component;

/**
 * Kafka event publisher using Spring Cloud Stream's {@link StreamBridge}.
 *
 * <p>{@code StreamBridge} allows imperative (non-functional) code to publish
 * messages to named output bindings without requiring a {@code Supplier} bean.
 * This is ideal for sending events from service-layer business logic where
 * the trigger is a side-effect rather than a scheduled poll.
 *
 * <h3>Usage Example</h3>
 * <pre>
 *   telemetryEventPublisher.publishAnomaly(enrichedEvent);
 *   telemetryEventPublisher.publishAlert(alert);
 * </pre>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TelemetryEventPublisher {

    /** StreamBridge for imperative publishing to named Spring Cloud Stream bindings. */
    private final StreamBridge streamBridge;

    // ── Binding names (must match application.yml bindings) ──────────────────

    private static final String ANOMALY_BINDING = "anomalyProducer-out-0";
    private static final String ALERT_BINDING   = "alertRouter-out-0";

    // =========================================================================
    // Public API
    // =========================================================================

    /**
     * Publishes an anomalous telemetry event to the {@code sensor-anomaly-detected} topic.
     * Downstream consumers (persistence service, alert router) react to this event.
     *
     * @param event the enriched telemetry event flagged as anomalous
     */
    public void publishAnomaly(TelemetryEventDto event) {
        log.info("Publishing anomaly event | machineId={} severity={}",
            event.getMachineId(), event.getSeverity());

        boolean sent = streamBridge.send(ANOMALY_BINDING, event);

        if (!sent) {
            log.error("Failed to publish anomaly event to binding={} for machineId={}",
                ANOMALY_BINDING, event.getMachineId());
        }
    }

    /**
     * Publishes a high-severity {@link SafetyAlertDto} to the FCM alert pipeline topic.
     * The downstream consumer dispatches the payload via Firebase Cloud Messaging.
     *
     * @param alert the fully formed safety alert
     */
    public void publishAlert(SafetyAlertDto alert) {
        log.info("Publishing safety alert | machineId={} severity={} alertId={}",
            alert.getMachineId(), alert.getSeverity(), alert.getAlertId());

        boolean sent = streamBridge.send(ALERT_BINDING, alert);

        if (!sent) {
            log.error("Failed to publish safety alert to binding={} alertId={}",
                ALERT_BINDING, alert.getAlertId());
        }
    }
}
