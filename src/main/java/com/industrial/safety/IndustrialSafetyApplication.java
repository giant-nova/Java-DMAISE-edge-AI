package com.industrial.safety;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Entry point for the Distributed Multi-Agent Industrial Safety Ecosystem.
 *
 * <p>Key framework features enabled here:
 * <ul>
 *   <li>Virtual Threads – configured via {@code spring.threads.virtual.enabled=true} in YAML,
 *       which instructs Spring Boot to use {@code VirtualThreadTaskExecutor} for Tomcat,
 *       {@code @Async}, and scheduled tasks automatically.</li>
 *   <li>Configuration Properties – scans all {@code @ConfigurationProperties} beans in the
 *       {@code com.industrial.safety} package tree.</li>
 *   <li>Async – enables {@code @Async} support for non-blocking fire-and-forget operations
 *       (e.g., FCM push dispatch, AI agent invocations).</li>
 *   <li>Scheduling – enables {@code @Scheduled} for periodic telemetry aggregation and
 *       health-check broadcasts.</li>
 *   <li>Caching – enables Spring's {@code @Cacheable} / {@code @CacheEvict} driven by
 *       Caffeine (L1) and Redis (L2) as configured in application.yml.</li>
 * </ul>
 */
@SpringBootApplication
@ConfigurationPropertiesScan("com.industrial.safety")
@EnableAsync
@EnableScheduling
@EnableCaching
public class IndustrialSafetyApplication {

    public static void main(String[] args) {
        SpringApplication.run(IndustrialSafetyApplication.class, args);
    }
}
