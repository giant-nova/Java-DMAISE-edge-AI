package com.industrial.safety.agent;

import dev.langchain4j.service.SystemMessage;
import dev.langchain4j.service.UserMessage;

/**
 * LangChain4j AI Service interface for autonomous industrial safety decisions.
 *
 * <p>LangChain4j's {@code @AiService} annotation (applied on the implementation
 * class in {@link SafetyAgentService}) proxies this interface and routes method calls
 * to the configured {@link dev.langchain4j.model.chat.ChatLanguageModel}.
 *
 * <p>The {@code @SystemMessage} annotation injects a persistent system prompt that
 * establishes the agent's role, constraints, and output format. The {@code @UserMessage}
 * annotation constructs the per-invocation prompt using the method parameter values.
 *
 * <h3>Design Notes</h3>
 * <ul>
 *   <li>All responses are structured to be machine-parseable JSON so the calling service
 *       can extract the {@code triggerAlert} flag and {@code severity} without free-text parsing.</li>
 *   <li>Temperature is set to 0.1 in {@code AiConfig} to ensure deterministic,
 *       reproducible safety decisions.</li>
 * </ul>
 */
public interface SafetyAgent {

    /**
     * Evaluates a sensor anomaly and returns a structured safety assessment.
     *
     * @param machineId          the identifier of the affected machine
     * @param zone               the facility zone
     * @param sensorType         the type of sensor that triggered the anomaly
     *                           (e.g., "TEMPERATURE", "VIBRATION", "PRESSURE")
     * @param currentValue       the current anomalous reading value
     * @param unit               the measurement unit (e.g., "°C", "mm/s", "bar")
     * @param threshold          the configured safety threshold for this sensor
     * @param runtimeHours       cumulative hours since last maintenance
     * @param historicalContext  a brief summary of recent anomaly history for this machine
     * @return a JSON-structured {@link SafetyAssessment} record
     */
    @SystemMessage("""
        You are an expert Industrial Safety AI Agent embedded in a real-time machine monitoring system.
        Your role is to evaluate sensor anomalies from industrial machinery and make autonomous safety decisions.

        RESPONSIBILITIES:
        - Assess whether an anomalous sensor reading poses an immediate safety risk.
        - Determine the appropriate severity level: LOW, MEDIUM, HIGH, or CRITICAL.
        - Decide whether to trigger an immediate alert to field operators.
        - Provide a concise, actionable recommended action.
        - Provide an estimated time-to-failure if the condition is not addressed.

        DECISION RULES:
        - CRITICAL: Immediate threat to personnel safety or catastrophic equipment failure. ALWAYS trigger alert.
        - HIGH: Significant equipment damage risk within hours. Trigger alert.
        - MEDIUM: Elevated risk, schedule urgent maintenance. Trigger alert if threshold exceeded by > 20%.
        - LOW: Monitoring advisory, schedule preventive maintenance. No immediate alert required.

        CONSTRAINTS:
        - Err on the side of caution — safety of personnel is the highest priority.
        - Base decisions on the sensor type, magnitude of deviation, runtime hours, and historical context.
        - Keep recommended_action concise (max 50 words) and actionable for a field operator.

        OUTPUT FORMAT (respond ONLY with valid JSON, no markdown):
        {
          "triggerAlert": true | false,
          "severity": "CRITICAL | HIGH | MEDIUM | LOW",
          "anomalyTitle": "<short alert title, max 10 words>",
          "anomalyDescription": "<technical explanation, max 100 words>",
          "recommendedAction": "<field operator action, max 50 words>",
          "estimatedTimeToFailure": "<e.g., '2 hours', 'Immediate', 'Within 24 hours'>",
          "confidenceScore": 0.0–1.0
        }
        """)
    @UserMessage("""
        ANOMALY DETECTED — Evaluate the following sensor reading:

        Machine ID: {{machineId}}
        Zone: {{zone}}
        Sensor Type: {{sensorType}}
        Current Reading: {{currentValue}} {{unit}}
        Safety Threshold: {{threshold}} {{unit}}
        Deviation: {{currentValue}} exceeds threshold by a significant margin.
        Cumulative Runtime Hours: {{runtimeHours}} hours
        Historical Context: {{historicalContext}}

        Provide your safety assessment in the required JSON format.
        """)
    String evaluateAnomaly(
        String machineId,
        String zone,
        String sensorType,
        double currentValue,
        String unit,
        double threshold,
        double runtimeHours,
        String historicalContext
    );
}
