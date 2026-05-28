package com.industrial.safety.controller;

import com.industrial.safety.model.dto.SafetyAlertDto;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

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
    // TODO: Inject SafetyAlertRepository for persistence-backed queries

    /**
     * Returns active (unacknowledged) safety alerts.
     * TODO: Replace with repository query.
     */
    @GetMapping
    @PreAuthorize("hasRole('OPERATOR') or hasRole('SUPERVISOR')")
    public ResponseEntity<List<SafetyAlertDto>> getActiveAlerts() {
        // Placeholder – replace with real repository call
        return ResponseEntity.ok(List.of());
    }

    /**
     * Acknowledges an alert, suppressing further push notifications for it.
     *
     * @param alertId the UUID of the alert to acknowledge
     */
    @PatchMapping("/{alertId}/acknowledge")
    @PreAuthorize("hasRole('OPERATOR') or hasRole('SUPERVISOR')")
    public ResponseEntity<Void> acknowledgeAlert(@PathVariable String alertId) {
        log.info("Alert acknowledged | alertId={}", alertId);
        // TODO: Update alert status in repository
        // Broadcast acknowledgement to all subscribed dashboards
        messagingTemplate.convertAndSend(
            "/topic/alerts/acknowledged",
            alertId
        );
        return ResponseEntity.noContent().build();
    }
}
