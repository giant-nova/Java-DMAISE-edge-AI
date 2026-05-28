package com.industrial.safety.repository;

import com.industrial.safety.model.entity.MachineTelemetry;
import com.industrial.safety.model.entity.MachineTelemetry.Severity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Spring Data JPA repository for {@link MachineTelemetry} entities.
 *
 * <p>All read operations are optimized with database indexes defined on the entity.
 * Heavy analytical queries (time-series aggregations, rolling averages) should be
 * offloaded to a TimescaleDB extension or a dedicated OLAP store in production.
 */
@Repository
public interface MachineTelemetryRepository extends JpaRepository<MachineTelemetry, UUID> {

    /** Latest N readings for a specific machine, ordered by recording time descending. */
    List<MachineTelemetry> findTopNByMachineIdOrderByRecordedAtDesc(String machineId, Pageable pageable);

    /** All anomalous readings for a machine within a time window. */
    @Query("""
        SELECT t FROM MachineTelemetry t
        WHERE t.machineId = :machineId
          AND t.anomaly   = true
          AND t.recordedAt BETWEEN :from AND :to
        ORDER BY t.recordedAt DESC
        """)
    List<MachineTelemetry> findAnomaliesByMachineAndTimeRange(
        @Param("machineId") String machineId,
        @Param("from")      Instant from,
        @Param("to")        Instant to
    );

    /** All readings above a given severity (paginated). */
    Page<MachineTelemetry> findBySeverityGreaterThanEqualOrderByRecordedAtDesc(
        Severity severity, Pageable pageable
    );

    /** Count anomalies per machine in the last N hours. */
    @Query("""
        SELECT t.machineId, COUNT(t) AS anomalyCount
        FROM MachineTelemetry t
        WHERE t.anomaly = true
          AND t.recordedAt >= :since
        GROUP BY t.machineId
        ORDER BY anomalyCount DESC
        """)
    List<Object[]> countAnomaliesPerMachineSince(@Param("since") Instant since);

    /** Unacknowledged critical alerts. */
    List<MachineTelemetry> findByAnomalyTrueAndSeverityAndAlertDispatchedFalse(Severity severity);
}
