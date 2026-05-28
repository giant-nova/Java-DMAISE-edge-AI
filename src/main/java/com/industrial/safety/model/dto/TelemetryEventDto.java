package com.industrial.safety.model.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.industrial.safety.model.entity.MachineTelemetry.Severity;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.PositiveOrZero;
import lombok.Builder;
import lombok.Value;
import lombok.extern.jackson.Jacksonized;

import java.time.Instant;
import java.util.UUID;

/**
 * Immutable Data Transfer Object for machine sensor telemetry.
 *
 * <p>This record flows through the entire system pipeline:
 * <ol>
 *   <li>Deserialized from a Kafka message payload by {@code TelemetryConsumer}.</li>
 *   <li>Enriched and anomaly-flagged by {@code TelemetryProcessingService}.</li>
 *   <li>Broadcast over WebSocket STOMP to the Android mobile client.</li>
 *   <li>Forwarded to the {@code SafetyAgentService} when an anomaly is detected.</li>
 * </ol>
 *
 * <p>Uses Lombok's {@code @Value} for full immutability and {@code @Jacksonized}
 * for Jackson deserialization compatibility with the {@code @Builder} pattern.
 */
@Value
@Builder
@Jacksonized
@JsonInclude(JsonInclude.Include.NON_NULL)
public class TelemetryEventDto {

    /** Auto-assigned UUID – set by the server on ingestion if absent from the payload. */
    UUID id;

    /** Unique identifier of the reporting machine (required). */
    @NotBlank(message = "machineId must not be blank")
    String machineId;

    /** Human-readable machine name. */
    String machineName;

    /** Facility zone or production line label. */
    String zone;

    // ── Sensor Readings ────────────────────────────────────────────────────────

    /** Temperature in degrees Celsius. */
    @PositiveOrZero
    Double temperatureCelsius;

    /** Vibration RMS in mm/s. */
    @PositiveOrZero
    Double vibrationRmsMmS;

    /** Pressure in bar. */
    @PositiveOrZero
    Double pressureBar;

    /** Current draw in amps. */
    @PositiveOrZero
    Double currentAmps;

    /** Rotation speed in RPM. */
    @PositiveOrZero
    Double speedRpm;

    /** Cumulative runtime hours since last maintenance. */
    @PositiveOrZero
    Double runtimeHours;

    // ── Anomaly Detection Output (populated by server) ─────────────────────────

    /** Whether this reading was classified as anomalous. */
    @Builder.Default
    boolean anomaly = false;

    /** Computed severity level. */
    @Builder.Default
    Severity severity = Severity.NONE;

    /** Human-readable anomaly description from the AI agent. */
    String anomalyDescription;

    /** Recommended maintenance / safety action from the Predictive Maintenance agent. */
    String recommendedAction;

    /** Whether an FCM push notification has been sent for this event. */
    @Builder.Default
    boolean alertDispatched = false;

    // ── Timestamps ─────────────────────────────────────────────────────────────

    /** Original sensor reading timestamp (set by the IoT device). */
    @NotNull
    @PastOrPresent
    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", timezone = "UTC")
    Instant recordedAt;
}
