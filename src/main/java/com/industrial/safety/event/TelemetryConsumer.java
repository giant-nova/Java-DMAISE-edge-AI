package com.industrial.safety.event;

import com.industrial.safety.model.dto.TelemetryEventDto;
import com.industrial.safety.service.TelemetryProcessingService;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.observation.annotation.Observed;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.Message;
import org.springframework.stereotype.Component;

import java.util.function.Consumer;

/**
 * Spring Cloud Stream functional consumer that ingests raw machine telemetry
 * from the Kafka topic {@code sensor-telemetry-raw}.
 *
 * <h3>Binding Convention</h3>
 * The bean name {@code telemetryConsumer} maps to the Spring Cloud Stream binding
 * {@code telemetryConsumer-in-0} declared in {@code application.yml}:
 * <pre>
 *   spring.cloud.stream.function.definition: telemetryConsumer
 *   spring.cloud.stream.bindings.telemetryConsumer-in-0.destination: sensor-telemetry-raw
 * </pre>
 *
 * <h3>Error Handling</h3>
 * <ul>
 *   <li>3 automatic retries with exponential back-off (configured in YAML).</li>
 *   <li>Messages exceeding the retry budget land in the Dead-Letter Queue (DLQ)
 *       {@code sensor-telemetry-raw.DLQ} for offline inspection.</li>
 *   <li>Structural deserialization failures are caught here and logged with the
 *       raw Kafka offset for forensic replay.</li>
 * </ul>
 *
 * <h3>Observability</h3>
 * <ul>
 *   <li>The {@code @Observed} annotation wraps each invocation in a Micrometer
 *       Observation, automatically recording duration, error rate, and injecting
 *       a trace ID propagated from the Kafka message headers (W3C TraceContext).</li>
 *   <li>A custom {@code telemetry.messages.received} counter enables the
 *       Prometheus RED dashboard.</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TelemetryConsumer {

    private final TelemetryProcessingService telemetryProcessingService;
    private final MeterRegistry             meterRegistry;

    // -------------------------------------------------------------------------
    // Spring Cloud Stream Consumer Bean
    // -------------------------------------------------------------------------

    /**
     * Functional consumer bean bound to the {@code telemetryConsumer-in-0} channel.
     *
     * <p>The method accepts a Spring {@link Message} wrapper so we can read Kafka
     * metadata headers (partition, offset, key, timestamp) alongside the payload.
     *
     * <p><b>Virtual Thread note:</b> Because {@code spring.threads.virtual.enabled=true},
     * this consumer is dispatched on a virtual thread per message, eliminating platform
     * thread pool exhaustion under burst traffic.
     *
     * @return a {@link Consumer} of {@link Message}<{@link TelemetryEventDto}>
     */
    @Bean
    @Observed(
        name        = "telemetry.consumer",
        contextualName = "kafka-telemetry-ingestion",
        lowCardinalityKeyValues = {"component", "TelemetryConsumer"}
    )
    public Consumer<Message<TelemetryEventDto>> telemetryConsumer() {
        return message -> {
            TelemetryEventDto event   = message.getPayload();
            String            topic   = extractHeader(message, KafkaHeaders.RECEIVED_TOPIC);
            Integer           partition = extractHeader(message, KafkaHeaders.RECEIVED_PARTITION);
            Long              offset  = extractHeader(message, KafkaHeaders.OFFSET);

            log.debug(
                "Received telemetry | machineId={} topic={} partition={} offset={}",
                event.getMachineId(), topic, partition, offset
            );

            // Increment Prometheus counter (rate metric in RED)
            meterRegistry.counter(
                "telemetry.messages.received",
                "machineId", event.getMachineId(),
                "zone",      event.getZone() != null ? event.getZone() : "unknown"
            ).increment();

            try {
                // Delegate to the service layer for anomaly detection,
                // WebSocket broadcast, and persistence
                telemetryProcessingService.process(event);

            } catch (Exception ex) {
                // Log and re-throw so Spring Cloud Stream's retry + DLQ machinery
                // can take over; avoid swallowing the exception silently
                meterRegistry.counter(
                    "telemetry.messages.error",
                    "machineId", event.getMachineId(),
                    "errorType", ex.getClass().getSimpleName()
                ).increment();

                log.error(
                    "Error processing telemetry | machineId={} offset={} error={}",
                    event.getMachineId(), offset, ex.getMessage(), ex
                );

                // Re-throw triggers Spring Cloud Stream retry → DLQ on exhaustion
                throw new RuntimeException("Telemetry processing failed", ex);
            }
        };
    }

    // -------------------------------------------------------------------------
    // Helper
    // -------------------------------------------------------------------------

    @SuppressWarnings("unchecked")
    private <T> T extractHeader(Message<?> message, String headerName) {
        Object value = message.getHeaders().get(headerName);
        return value != null ? (T) value : null;
    }
}
