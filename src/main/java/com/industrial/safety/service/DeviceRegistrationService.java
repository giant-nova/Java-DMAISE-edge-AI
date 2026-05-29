package com.industrial.safety.service;

import com.industrial.safety.model.entity.DeviceRegistration;
import com.industrial.safety.repository.DeviceRegistrationRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

/**
 * Service to manage and query FCM device registrations for safety alert routing.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DeviceRegistrationService {

    private final DeviceRegistrationRepository repository;

    /**
     * Retrieves all active FCM push tokens registered for operators in the given facility zone.
     *
     * @param zone the zone name (e.g. "Zone-A")
     * @return list of active FCM tokens
     */
    @Transactional(readOnly = true)
    public List<String> getActiveFcmTokensByZone(String zone) {
        if (zone == null || zone.isBlank()) {
            return List.of();
        }
        return repository.findFcmTokensByZoneAndActiveTrue(zone);
    }

    /**
     * Registers a new device or updates an existing registration.
     *
     * @param registration the device details to save
     * @return the saved registration
     */
    @Transactional
    public DeviceRegistration registerDevice(DeviceRegistration registration) {
        log.info("Registering/updating FCM device token for operator={}", registration.getOperatorId());
        registration.setLastSeenAt(Instant.now());
        return repository.save(registration);
    }
}
