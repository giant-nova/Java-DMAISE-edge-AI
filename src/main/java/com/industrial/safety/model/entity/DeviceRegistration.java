package com.industrial.safety.model.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Instant;
import java.util.UUID;

/**
 * JPA entity representing a mobile operator device registration for Firebase Cloud Messaging.
 */
@Entity
@Table(
    name = "device_registrations",
    indexes = {
        @Index(name = "idx_device_operator_id", columnList = "operator_id"),
        @Index(name = "idx_device_zone",        columnList = "zone")
    }
)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class DeviceRegistration {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", updatable = false, nullable = false)
    private UUID id;

    @Column(name = "operator_id", nullable = false, length = 128)
    private String operatorId;

    @Column(name = "fcm_token", nullable = false, unique = true, length = 512)
    private String fcmToken;

    @Column(name = "zone", length = 64)
    private String zone;

    @Column(name = "device_model", length = 128)
    private String deviceModel;

    @Column(name = "app_version", length = 32)
    private String appVersion;

    @CreationTimestamp
    @Column(name = "registered_at", nullable = false, updatable = false)
    private Instant registeredAt;

    @UpdateTimestamp
    @Column(name = "last_seen_at", nullable = false)
    private Instant lastSeenAt;

    @Column(name = "active", nullable = false)
    @Builder.Default
    private boolean active = true;
}
