package com.industrial.safety.controller;

import com.industrial.safety.model.dto.SafetyAlertDto;
import com.industrial.safety.model.dto.TelemetryEventDto;
import com.industrial.safety.model.entity.MachineTelemetry;
import com.industrial.safety.model.entity.SafetyAlert;
import com.industrial.safety.repository.SafetyAlertRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * REST controller for querying and managing safety alerts.
 *
 * <p>Provides endpoints for the Android app and web dashboard to:
 * <ul>
 *   <li>Retrieve active / historical alerts</li>
 *   <li>Acknowledge alerts (suppress notifications)</li>
 *   <li>Manually broadcast a test alert over WebSocket</li>
 * </ul>
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/alerts")
@RequiredArgsConstructor
public class AlertController {

    private final SimpMessagingTemplate messagingTemplate;
    private final SafetyAlertRepository safetyAlertRepository;

    /**
     * Returns active (unacknowledged) safety alerts.
     */
    @GetMapping
    @PreAuthorize("hasRole('OPERATOR') or hasRole('SUPERVISOR')")
    public ResponseEntity<List<SafetyAlertDto>> getActiveAlerts() {
        log.debug("Fetching active (unacknowledged) safety alerts");
        List<SafetyAlertDto> activeAlerts = safetyAlertRepository.findByAcknowledgedFalseOrderByAlertGeneratedAtDesc()
            .stream()
            .map(this::mapToDto)
            .collect(Collectors.toList());
        return ResponseEntity.ok(activeAlerts);
    }

    /**
     * Acknowledges an alert, suppressing further push notifications for it.
     *
     * @param alertId the UUID of the alert to acknowledge
     * @param principal the authenticated user principal
     */
    @PatchMapping("/{alertId}/acknowledge")
    @PreAuthorize("hasRole('OPERATOR') or hasRole('SUPERVISOR')")
    public ResponseEntity<Void> acknowledgeAlert(
        @PathVariable String alertId,
        Principal principal
    ) {
        log.info("Alert acknowledged | alertId={} by={}", alertId, principal != null ? principal.getName() : "system");
        
        try {
            UUID id = UUID.fromString(alertId);
            safetyAlertRepository.findById(id).ifPresent(alert -> {
                alert.setAcknowledged(true);
                alert.setAcknowledgedAt(Instant.now());
                if (principal != null) {
                    alert.setAcknowledgedBy(principal.getName());
                } else {
                    alert.setAcknowledgedBy("system");
                }
                safetyAlertRepository.save(alert);
            });
        } catch (IllegalArgumentException e) {
            log.error("Invalid UUID format for alert acknowledgement: {}", alertId);
            return ResponseEntity.badRequest().build();
        }

        // Broadcast acknowledgement to all subscribed dashboards
        messagingTemplate.convertAndSend(
            "/topic/alerts/acknowledged",
            alertId
        );
        return ResponseEntity.noContent().build();
    }

    // =========================================================================
    // Helpers
    // =========================================================================

    private SafetyAlertDto mapToDto(SafetyAlert entity) {
        TelemetryEventDto triggeringReading = null;
        if (entity.getTelemetry() != null) {
            MachineTelemetry t = entity.getTelemetry();
            triggeringReading = TelemetryEventDto.builder()
                .id(t.getId())
                .machineId(t.getMachineId())
                .machineName(t.getMachineName())
                .zone(t.getZone())
                .temperatureCelsius(t.getTemperatureCelsius())
                .vibrationRmsMmS(t.getVibrationRmsMmS())
                .pressureBar(t.getPressureBar())
                .currentAmps(t.getCurrentAmps())
                .speedRpm(t.getSpeedRpm())
                .runtimeHours(t.getRuntimeHours())
                .anomaly(t.isAnomaly())
                .severity(t.getSeverity())
                .anomalyDescription(t.getAnomalyDescription())
                .recommendedAction(t.getRecommendedAction())
                .alertDispatched(t.isAlertDispatched())
                .recordedAt(t.getRecordedAt())
                .build();
        }

        return SafetyAlertDto.builder()
            .alertId(entity.getId())
            .machineId(entity.getMachineId())
            .machineName(entity.getMachineName())
            .zone(entity.getZone())
            .severity(entity.getSeverity())
            .title(entity.getTitle())
            .body(entity.getBody())
            .recommendedAction(entity.getRecommendedAction())
            .triggeringReading(triggeringReading)
            .confidenceScore(entity.getConfidenceScore())
            .alertGeneratedAt(entity.getAlertGeneratedAt())
            .fcmTokens(List.of())
            .build();
    }
}
