package com.industrial.safety.repository;

import com.industrial.safety.model.entity.SafetyAlert;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

/**
 * Spring Data JPA repository for {@link SafetyAlert} entities.
 */
@Repository
public interface SafetyAlertRepository extends JpaRepository<SafetyAlert, UUID> {

    /** Returns active (unacknowledged) safety alerts, ordered by generation time descending. */
    List<SafetyAlert> findByAcknowledgedFalseOrderByAlertGeneratedAtDesc();
}
