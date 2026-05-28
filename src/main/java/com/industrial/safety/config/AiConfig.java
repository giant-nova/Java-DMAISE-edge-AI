package com.industrial.safety.config;

import dev.langchain4j.memory.chat.MessageWindowChatMemory;
import dev.langchain4j.model.chat.ChatLanguageModel;
import dev.langchain4j.model.openai.OpenAiChatModel;
import dev.langchain4j.model.ollama.OllamaChatModel;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.model.embedding.onnx.allminilml6v2.AllMiniLmL6V2EmbeddingModel;
import dev.langchain4j.store.embedding.EmbeddingStore;
import dev.langchain4j.store.embedding.inmemory.InMemoryEmbeddingStore;
import dev.langchain4j.rag.content.retriever.EmbeddingStoreContentRetriever;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Profile;

import java.time.Duration;

/**
 * LangChain4j AI infrastructure configuration.
 *
 * <p>Wires up the language models, embedding model, vector store, and chat memory
 * used by the autonomous {@code SafetyAgentService} and
 * {@code PredictiveMaintenanceAgentService}.
 *
 * <h3>Provider Strategy</h3>
 * <ul>
 *   <li><b>Default (dev/prod)</b> – OpenAI GPT-4o via {@code OpenAiChatModel}.</li>
 *   <li><b>Local fallback</b> – Ollama Mistral 7B activated via the {@code local} profile,
 *       useful for air-gapped industrial environments.</li>
 * </ul>
 */
@Slf4j
@Configuration
public class AiConfig {

    // ── OpenAI properties ──────────────────────────────────────────────────────
    @Value("${app.ai.openai.api-key}")
    private String openAiApiKey;

    @Value("${app.ai.openai.model-name:gpt-4o}")
    private String openAiModelName;

    @Value("${app.ai.openai.temperature:0.1}")
    private double openAiTemperature;

    @Value("${app.ai.openai.max-tokens:1024}")
    private int openAiMaxTokens;

    @Value("${app.ai.openai.timeout-seconds:30}")
    private int openAiTimeoutSeconds;

    // ── Ollama properties ──────────────────────────────────────────────────────
    @Value("${app.ai.ollama.base-url:http://localhost:11434}")
    private String ollamaBaseUrl;

    @Value("${app.ai.ollama.model-name:mistral}")
    private String ollamaModelName;

    @Value("${app.ai.ollama.temperature:0.1}")
    private double ollamaTemperature;

    // ── Memory ─────────────────────────────────────────────────────────────────
    @Value("${app.ai.memory.max-messages:20}")
    private int memoryMaxMessages;

    // =========================================================================
    // Language Models
    // =========================================================================

    /**
     * Primary LLM: OpenAI GPT-4o.
     * Used in production and default dev profile.
     */
    @Bean
    @Primary
    @Profile("!local")
    public ChatLanguageModel openAiChatModel() {
        log.info("Configuring OpenAI ChatLanguageModel [model={}]", openAiModelName);
        return OpenAiChatModel.builder()
            .apiKey(openAiApiKey)
            .modelName(openAiModelName)
            .temperature(openAiTemperature)
            .maxTokens(openAiMaxTokens)
            .timeout(Duration.ofSeconds(openAiTimeoutSeconds))
            .logRequests(false)
            .logResponses(false)
            .build();
    }

    /**
     * Local LLM: Ollama (Mistral 7B).
     * Activated with Spring profile {@code local} for air-gapped environments.
     */
    @Bean
    @Primary
    @Profile("local")
    public ChatLanguageModel ollamaChatModel() {
        log.info("Configuring Ollama ChatLanguageModel [model={}] at {}", ollamaModelName, ollamaBaseUrl);
        return OllamaChatModel.builder()
            .baseUrl(ollamaBaseUrl)
            .modelName(ollamaModelName)
            .temperature(ollamaTemperature)
            .build();
    }

    // =========================================================================
    // Embedding Model (for RAG – Safety Knowledge Base)
    // =========================================================================

    /**
     * Local ONNX embedding model (all-MiniLM-L6-v2, 384 dims).
     * Runs entirely in-process – no external API calls required.
     * Suitable for embedding safety rule documents into the vector store.
     */
    @Bean
    public EmbeddingModel embeddingModel() {
        return new AllMiniLmL6V2EmbeddingModel();
    }

    // =========================================================================
    // Vector Store (Embedding Store)
    // =========================================================================

    /**
     * In-memory embedding store for development.
     *
     * <p>Replace with {@code PgVectorEmbeddingStore} (configured via
     * {@code langchain4j-pgvector}) in production to persist safety knowledge
     * documents across restarts.
     *
     * <pre>
     * // Production example:
     * return PgVectorEmbeddingStore.builder()
     *     .host("postgres-host").port(5432)
     *     .database("safety_db").user("...").password("...")
     *     .table("safety_embeddings").dimension(384)
     *     .build();
     * </pre>
     */
    @Bean
    public EmbeddingStore embeddingStore() {
        return new InMemoryEmbeddingStore<>();
    }

    // =========================================================================
    // RAG Content Retriever
    // =========================================================================

    /**
     * Retrieval-Augmented Generation content retriever.
     * Attached to agent service classes to ground LLM decisions in
     * the industrial safety knowledge base (ISO standards, machine manuals).
     */
    @Bean
    public EmbeddingStoreContentRetriever contentRetriever(
            EmbeddingStore embeddingStore,
            EmbeddingModel embeddingModel) {
        return EmbeddingStoreContentRetriever.builder()
            .embeddingStore(embeddingStore)
            .embeddingModel(embeddingModel)
            .maxResults(5)
            .minScore(0.7)
            .build();
    }

    // =========================================================================
    // Chat Memory Factory
    // =========================================================================

    /**
     * Creates a windowed chat memory for a given agent session.
     * Each machine / operator session gets its own memory instance to prevent
     * cross-context contamination.
     *
     * @param id a unique session identifier (e.g., machineId + operatorId)
     * @return a scoped {@link MessageWindowChatMemory}
     */
    public MessageWindowChatMemory createMemory(String id) {
        return MessageWindowChatMemory.builder()
            .id(id)
            .maxMessages(memoryMaxMessages)
            .build();
    }
}
