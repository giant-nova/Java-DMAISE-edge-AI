package com.industrial.safety.repository;

import com.industrial.safety.model.entity.DeviceRegistration;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

/**
 * Spring Data JPA repository for {@link DeviceRegistration} entities.
 */
@Repository
public interface DeviceRegistrationRepository extends JpaRepository<DeviceRegistration, UUID> {

    /** Finds all active device registrations matching a specific zone. */
    List<DeviceRegistration> findByZoneAndActiveTrue(String zone);

    /** Query-optimized projection to retrieve only the FCM tokens of active devices in a zone. */
    @Query("SELECT d.fcmToken FROM DeviceRegistration d WHERE d.zone = :zone AND d.active = true")
    List<String> findFcmTokensByZoneAndActiveTrue(@Param("zone") String zone);
}
