# Distributed Multi-Agent Industrial Safety Ecosystem
=====================================================

Welcome to the **Distributed Multi-Agent Industrial Safety Ecosystem** codebase. This project is a state-of-the-art, high-throughput backend system engineered in **Java 21** and **Spring Boot 3.5.0**, leveraging **virtual threads** for massive concurrent scalability. It is designed to ingest raw IoT machine telemetry, detect anomalies in real-time using deterministic limits, delegate complex safety evaluations to **autonomous AI agents** powered by **LangChain4j**, and propagate high-priority safety alerts to field operators via **Firebase Cloud Messaging (FCM)** and real-time **WebSockets**.

This document serves as a comprehensive developer handbook and architectural specification. It is structured so that any developer or AI coding agent can immediately comprehend the system's design, operational characteristics, and current backlog to begin contributing effectively.

---

## 🚀 Architectural Overview

The system operates as an event-driven processing pipeline, coordinating multiple services and protocols:

```mermaid
flowchart TD
    subgraph Ingestion ["Ingestion Layers"]
        K[Kafka Inbound: sensor-telemetry-raw] --> |Virtual Thread| TC[TelemetryConsumer]
        R[REST API: /api/v1/telemetry/ingest] --> TC
        W[STOMP WebSocket Inbound] --> TC
    end

    subgraph Processing ["Core Pipeline (TelemetryProcessingService)"]
        TC --> |1. Validate & Assign ID| VAL[Validation]
        VAL --> |2. Threshold Check| AD[Anomaly Detection]
        AD --> |3. Enrich DTO| ENR[Enriched Telemetry]
        ENR --> |4. WebSocket Pub| WSB[Broadcast to /topic/machines/.../telemetry]
        ENR --> |5. Trigger Async Agent IF Anomalous| AA[SafetyAgentService]
        ENR --> |6. Save to DB| JPA[Telemetry Repository]
    end

    subgraph AI_Agent ["AI Decision Engine (SafetyAgentService)"]
        AA --> |Virtual Thread| LA[LangChain4j SafetyAgent]
        LA --> |Structured JSON Response| LLM[LLM: OpenAI GPT-4o / Ollama Mistral]
        LLM --> |Assessment: triggerAlert=true| ACT[Action Dispatcher]
    end

    subgraph Output ["Notification & Event Routing"]
        ACT --> |Multicast Push| FCM[Firebase Cloud Messaging]
        ACT --> |Kafka Outbound: sensor-anomaly-detected| KB[Kafka streamBridge]
        ACT --> |Kafka Outbound: safety-alert-fcm-queue| KB
        ACT --> |WebSocket Broadcast| WSA[Broadcast to /topic/alerts]
    end

    classDef Ingestion fill:#1E2A38,stroke:#4B9CD3,stroke-width:2px,color:#fff;
    classDef Processing fill:#2A1E38,stroke:#C678DD,stroke-width:2px,color:#fff;
    classDef AI_Agent fill:#1E382A,stroke:#50FA7B,stroke-width:2px,color:#fff;
    classDef Output fill:#382E1E,stroke:#FFB86C,stroke-width:2px,color:#fff;

    class K,R,W,TC Ingestion;
    class VAL,AD,ENR,WSB,JPA Processing;
    class AA,LA,LLM,ACT AI_Agent;
    class FCM,KB,WSA Output;
```

---

## 🛠️ Core Technology Stack

1. **Runtime & Language**:
   - **Java 21**: Incorporates modern features like virtual threads (lightweight fibers running on carrier threads), Pattern Matching, Switch Expressions, and Records.
   - **Spring Boot 3.5.0**: Configured with virtual threads globally enabled (`spring.threads.virtual.enabled: true`) for high-throughput, non-blocking Tomcat and asynchronous task execution.
2. **Messaging & Event Streaming**:
   - **Apache Kafka**: Serves as the central nerve system for telemetry streaming.
   - **Spring Cloud Stream (Kafka Binder)**: Integrates declarative functional and imperative streams using `StreamBridge`.
3. **Artificial Intelligence**:
   - **LangChain4j (0.36.2)**: Orchestrates LLM routing, chat memory curation, PgVector embedding pipelines, and deterministic JSON-structured outputs.
   - **Primary Model**: OpenAI GPT-4o (configured with low `temperature: 0.1` for predictable, deterministic safety decisions).
   - **Fallback Model**: Local Ollama (running Mistral 7B) for offline processing.
4. **Data Store & Caching**:
   - **PostgreSQL 16**: Primary relational persistence using JPA/Hibernate.
   - **Flyway**: Handles database schema migrations (`V1__init_schema.sql`).
   - **Redis 7.0**: Distributed cache and session store.
   - **Caffeine**: Ultra-fast in-memory L1 cache layer.
5. **Observability**:
   - **Micrometer + Spring Boot Actuator**: Emits system metrics and exposes `/actuator/prometheus` endpoint.
   - **Micrometer Tracing + Brave**: Standardized distributed tracing, reporting tracing spans to a central Zipkin server.
6. **Security & Device Integrity**:
   - **OAuth2 Resource Server (JWT)**: Validates bearer tokens against an identity provider JWKS.
   - **Firebase App Check**: Rejects requests from spoofed or tampered Android mobile clients by verifying safety-critical Device Integrity headers (`X-Firebase-AppCheck`).

---

## 📂 Project Directory Structure

Below is the directory tree mapping the present architecture of `c:\JavaEdgeAi`:

```text
c:\JavaEdgeAi\
├── .gitignore
├── .vscode/                     # Editor configurations
├── docker/                      # Infrastructure provisioning scripts
│   ├── prometheus/
│   │   └── prometheus.yml
│   └── grafana/
│       └── provisioning/
├── docker-compose.yml           # Core local-dev microservice orchestration
├── pom.xml                      # Project dependencies & build lifecycle
├── target/                      # Maven build outputs
└── src/
    └── main/
        ├── java/com/industrial/safety/
        │   ├── IndustrialSafetyApplication.java    # Application entrypoint
        │   ├── agent/
        │   │   ├── SafetyAgent.java                # LangChain4j interface (System/User prompts)
        │   │   └── SafetyAgentService.java         # AI workflow, parser, & FCM multicast
        │   ├── config/
        │   │   ├── AiConfig.java                   # LLM & chat memory configuration
        │   │   ├── FirebaseConfig.java             # FCM initialization
        │   │   ├── ObservabilityConfig.java        # Prometheus & Micrometer bridges
        │   │   ├── SecurityConfig.java             # Stateless API filters & CORS configs
        │   │   └── WebSocketConfig.java            # STOMP broker, prefixes, & handshake auth
        │   ├── controller/
        │   │   ├── AlertController.java            # Alert querying & operator acknowledgements
        │   │   └── TelemetryController.java        # Dual REST/WebSocket telemetry ingestion
        │   ├── event/
        │   │   ├── TelemetryConsumer.java          # Kafka functional entrypoint (virtual threads)
        │   │   └── TelemetryEventPublisher.java    # Imperative Kafka publisher (StreamBridge)
        │   ├── model/
        │   │   ├── dto/
        │   │   │   ├── SafetyAlertDto.java         # Enriched alert payload
        │   │   │   └── TelemetryEventDto.java      # IoT sensor reading payload
        │   │   └── entity/
        │   │       └── MachineTelemetry.java       # DB-mapped telemetry entity
        │   ├── repository/
        │   │   └── MachineTelemetryRepository.java # JPA repository
        │   └── security/
        │       ├── FirebaseAppCheckFilter.java     # Android hardware integrity filter
        │       ├── JwtAuthenticationFilter.java    # Standard stateless API authenticator
        │       ├── JwtChannelInterceptor.java      # WebSocket STOMP handshake JWT validation
        │       └── JwtTokenProvider.java           # JWT generator & parser utility
        └── resources/
            ├── application.yml                     # Main YAML configuration properties
            ├── firebase-service-account.json       # FCM credentials (placeholder/external)
            └── db/
                └── migration/
                    └── V1__init_schema.sql         # Flyway schema definition (tables & indexes)
```

---

## 🎛️ Infrastructure Deployment Topology

The project bundles a pre-configured `docker-compose.yml` to provision the entire developer platform. Port assignments and health checks are detailed below:

| Container Name | Service | Exposed Port | Purpose | Health Check Command |
| :--- | :--- | :--- | :--- | :--- |
| **safety-postgres** | PostgreSQL 16 | `5432` | Relational persistence | `pg_isready -U safety_user -d safety_db` |
| **safety-redis** | Redis 7 | `6379` | L2 caching & sessions | `redis-cli ping` |
| **safety-kafka** | cp-kafka (KRaft) | `9092` | Telemetry event bus | `kafka-broker-api-versions --bootstrap-server localhost:9092` |
| **safety-kafka-ui**| Kafka UI | `8090` | Kafka inspection console| N/A |
| **safety-zipkin** | Zipkin 3 | `9411` | Distributed span tracing | N/A |
| **safety-prometheus**| Prometheus 2.53 | `9090` | Timeseries metrics aggregator| N/A |
| **safety-grafana** | Grafana 11.1 | `3000` | Analytics dashboards | N/A |

---

## 🛡️ Security Architecture

```mermaid
sequenceDiagram
    autonumber
    actor Android as Android App / Client
    participant FAppCheck as FirebaseAppCheckFilter
    participant JWTAuth as JwtAuthenticationFilter
    participant SecCtx as SecurityContextHolder
    participant Endpoint as API Endpoint (e.g. Telemetry Ingest)

    Android->>FAppCheck: Request + X-Firebase-AppCheck Header
    alt Device Integrity Fails
        FAppCheck-->>Android: HTTP 403 Forbidden (Integrity Failure)
    else Device Integrity Passes
        FAppCheck->>JWTAuth: Forward Request
    end

    JWTAuth->>JWTAuth: Parse Bearer JWT from Authorization Header
    alt JWT Token Invalid / Expired
        JWTAuth-->>Android: HTTP 401 Unauthorized
    else JWT Token Valid
        JWTAuth->>SecCtx: Populate Authenticated Principal (Roles, metadata)
        JWTAuth->>Endpoint: Proceed to Controller
        Endpoint-->>Android: HTTP 202 Accepted / Success
    end
```

### 1. Dual-Filter REST Pipeline
Every REST request traverses two custom pre-filters:
*   **`FirebaseAppCheckFilter`**: Evaluates the `X-Firebase-AppCheck` header to ensure requests originate exclusively from genuine, signed Android hardware (mitigating replay and automated API scraping).
*   **`JwtAuthenticationFilter`**: Inspects the W3C `Authorization: Bearer <JWT>` header, decodes the signature, and mounts the principal into Spring's `SecurityContext`.

### 2. Real-Time STOMP Handshake Authentication
Since WebSocket connections are persistent, normal HTTP filters only apply to the initial handshake. Inside [WebSocketConfig](file:///c:/JavaEdgeAi/src/main/java/com/industrial/safety/config/WebSocketConfig.java), a custom `JwtChannelInterceptor` interceptor is registered.
When a client sends a **`STOMP CONNECT`** frame, the interceptor extracts the bearer token, validates it against the security provider, and injects the authenticated session principal directly into the connection socket context, allowing `@MessageMapping` handlers to resolve the active `Principal` natively.

---

## 🧠 LangChain4j Autonomous Safety Agent

The core intelligence layer utilizes LangChain4j’s declarative interface model in `SafetyAgent.java`.

### Prompt Constraints & Rules
The AI Agent operates under strict operating rules configured in the system prompt:
- **Zero Hallucination JSON Formatting**: Instructs the LLM to output *only* a valid, machine-parseable JSON structure. Free text or markdown wrappings are prohibited.
- **Deterministic Action Matrix**:
  - `CRITICAL`: Immediate operator threat or absolute equipment failure. Always triggers alerts.
  - `HIGH`: Major risk of equipment damage. Triggers alerts.
  - `MEDIUM`: Elevated risk. Triggers alerts if the sensor reading exceeds the limit threshold by `> 20%`.
  - `LOW`: Monitoring advisory. Suppresses active alert routing.
- **Low Temperature (0.1)**: Forces deterministic and highly reproducible logic on safety evaluations.

### Structured Output JSON Schema
```json
{
  "triggerAlert": true,
  "severity": "CRITICAL",
  "anomalyTitle": "Industrial Boiler Level 3 Steam Temperature Critical Exceedance",
  "anomalyDescription": "Steam temperature registered 125.3°C, exceeding the 85.0°C safety boundary by 47.4%. Risk of thermal lock and gasket rupture.",
  "recommendedAction": "Isolate secondary thermal valves, engage high-flow coolant backup pumps, and evacuate secondary zone immediately.",
  "estimatedTimeToFailure": "Within 15 minutes",
  "confidenceScore": 0.98
}
```

---

## 🛠️ Code Conventions & Patterns

### 1. Virtual Thread Optimization
*   The project uses globally enabled virtual threads. Ensure that you **never block carrier threads**. Avoid `synchronized` blocks that trigger thread pinning on long-running network operations (e.g. LLM HTTP requests). Instead, favor Java `ReentrantLock` or stateless utility components.
*   The `@Async` annotation in `SafetyAgentService.evaluateAndAct(...)` automatically dispatches AI reasoning on Spring's virtual thread pool, preventing Kafka consumer latency spikes.

### 2. Observability & RED Metrics
Every major transaction is decorated with Micrometer’s `@Observed` annotation.
- Consistently populate tag metadata (e.g., `component`, `machineId`, `zone`).
- Avoid throwing raw exceptions; register custom exception counters in the Prometheus `MeterRegistry` to sustain error telemetry metrics.

---

## 📝 Present Implementation Gap & Todo Checklist

The following items represent the current gaps and backlog that subsequent coding agents or developers must address to wire up the complete architecture:

### 1. Persistence Layer Wiring
- [ ] **Telemetry Processing Integration**: In `TelemetryProcessingService.java` (lines 42, 130), inject the `MachineTelemetryRepository` and uncomment the persistence operation:
  ```java
  // TODO: telemetryRepository.save(mapToEntity(enrichedEvent));
  ```
- [ ] **Entity Mapping**: Implement `mapToEntity(...)` in `TelemetryProcessingService.java` to convert `TelemetryEventDto` fields into the JPA model `MachineTelemetry`.
- [ ] **Historical Context Aggregator**: In `SafetyAgentService.java` (lines 277-284), replace the placeholder `buildHistoricalContext(...)` method with an active query that reads the PostgreSQL database via `MachineTelemetryRepository` to count actual machine anomalies over the past 24 hours.

### 2. Mobile Device FCM Registration & Querying
- [ ] **Device Registration Repository**: Wire a JPA service (`DeviceRegistrationService`) to store and query operator device registration tokens based on their assigned facility zone.
- [ ] **Token Population**: In `SafetyAgentService.java` (line 250-251), inject `DeviceRegistrationService` and query active device tokens matching the anomaly's `zone` to populate `.fcmTokens(...)` instead of sending an empty `List.of()`.

### 3. Controller Actions
- [ ] **WebSocket Snapshots**: In `TelemetryController.java` (line 130), implement snapshot retrieval logic from the Redis cache in `subscribeMachine` and return the latest machine telemetry snapshot to the client queue topic (`/queue/machines/{machineId}/snapshot`).
- [ ] **Alert Persistence and Retrieval**: In `AlertController.java` (line 30), inject `SafetyAlertRepository` (which maps to table `safety_alerts`), query active unacknowledged alerts in `getActiveAlerts()`, and persist the status update in `acknowledgeAlert()`.

---

## 📝 Document Update Guidelines (For Coding Agents)

This file (`project.md`) is designed to be the single source of truth for the project. **When adding features or refactoring:**
1. **Append or Update Checklist Items**: As you complete tasks in the checklist, mark them completed (`- [x]`) and update related architecture sections.
2. **Document New Components**: If you add new packages, DTOs, or services, include them in the **Project Directory Structure** and explain their interaction in **Architectural Overview**.
3. **Format Standard**: Always maintain W3C-compliant Mermaid flowcharts, clear tables, and structured JSON schemas to ensure other agents can consume this file with 100% precision.

---

*Last Updated: 2026-05-28 by Antigravity AI*
