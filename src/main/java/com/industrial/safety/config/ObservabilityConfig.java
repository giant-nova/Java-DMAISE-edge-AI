package com.industrial.safety.config;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.jvm.*;
import io.micrometer.core.instrument.binder.system.ProcessorMetrics;
import io.micrometer.core.instrument.binder.system.UptimeMetrics;
import io.micrometer.observation.ObservationRegistry;
import io.micrometer.observation.aop.ObservedAspect;
import org.springframework.boot.actuate.autoconfigure.metrics.MeterRegistryCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.EnableAspectJAutoProxy;

import java.util.Map;

/**
 * Micrometer Observability configuration.
 *
 * <p>Wires up:
 * <ul>
 *   <li>{@link ObservedAspect} – enables {@code @Observed} annotations to produce
 *       timer/counter metrics and spans for any Spring bean method.</li>
 *   <li>Common JVM and system binders (GC, thread counts, heap, CPU) so Prometheus
 *       dashboards can show JVM health without extra instrumentation.</li>
 *   <li>Global common tags applied to all metrics (app name, environment).</li>
 * </ul>
 */
@Configuration
@EnableAspectJAutoProxy
public class ObservabilityConfig {

    /**
     * Enables {@code @Observed} AOP aspect so annotated methods automatically
     * create Micrometer Observations (which produce both metrics AND spans).
     */
    @Bean
    public ObservedAspect observedAspect(ObservationRegistry observationRegistry) {
        return new ObservedAspect(observationRegistry);
    }

    /**
     * Applies global common tags to every metric exported to Prometheus.
     * This ensures every metric in Grafana is filterable by app and environment.
     */
    @Bean
    public MeterRegistryCustomizer<MeterRegistry> commonTagsCustomizer() {
        return registry -> registry.config()
            .commonTags(
                "application", "industrial-safety-ecosystem",
                "team",        "platform-engineering"
            );
    }

    // ── JVM binders ─────────────────────────────────────────────────────────────

    @Bean public JvmGcMetrics             jvmGcMetrics()             { return new JvmGcMetrics(); }
    @Bean public JvmMemoryMetrics         jvmMemoryMetrics()         { return new JvmMemoryMetrics(); }
    @Bean public JvmThreadMetrics         jvmThreadMetrics()         { return new JvmThreadMetrics(); }
    @Bean public ClassLoaderMetrics       classLoaderMetrics()       { return new ClassLoaderMetrics(); }
    @Bean public ProcessorMetrics         processorMetrics()         { return new ProcessorMetrics(); }
    @Bean public UptimeMetrics            uptimeMetrics()            { return new UptimeMetrics(); }
}
