package com.voiceguard.semantic;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voiceguard.model.SemanticStatus;
import com.voiceguard.semantic.SemanticPromptBuilder.ChatRequest;
import jakarta.annotation.PreDestroy;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.net.http.HttpClient;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

@Lazy
@Component
public class OllamaClient {
    private static final int MAX_CHAT_BYTES = 64 * 1024;
    private static final int MAX_PROBE_BYTES = 256 * 1024;
    private final ObjectMapper mapper;
    private final SemanticAnalysisProperties properties;
    private final HttpClient transport;
    private final RestClient inference;
    private final RestClient probe;
    private final ThreadPoolExecutor executor;

    public OllamaClient(ObjectMapper mapper, SemanticAnalysisProperties properties) {
        this.mapper = mapper;
        this.properties = properties;
        transport = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(properties.connectionTimeout()).build();
        inference = restClient(properties.requestTimeout());
        Duration probeBudget = properties.connectionTimeout().compareTo(properties.requestTimeout()) < 0
                ? properties.connectionTimeout() : properties.requestTimeout();
        probe = restClient(probeBudget);
        int slots = properties.maxConcurrentRequests();
        executor = new ThreadPoolExecutor(slots, slots, 0, TimeUnit.MILLISECONDS, new ArrayBlockingQueue<>(slots),
                Thread.ofPlatform().daemon().name("ollama-inference-", 0).factory());
    }

    private RestClient restClient(Duration timeout) {
        var factory = new JdkClientHttpRequestFactory(transport);
        factory.setReadTimeout(timeout);
        return RestClient.builder().baseUrl(properties.baseUrl().toString()).requestFactory(factory).build();
    }

    ChatOutcome chat(ChatRequest request) {
        var task = new FutureTask<>(() -> requestChat(request));
        try {
            executor.execute(task);
        } catch (RejectedExecutionException exception) {
            return failed(SemanticStatus.OVERLOADED, false);
        }
        try {
            return task.get(properties.requestTimeout().toNanos(), TimeUnit.NANOSECONDS);
        } catch (TimeoutException exception) {
            return failed(SemanticStatus.TIMEOUT, true);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return failed(SemanticStatus.INTERRUPTED, false);
        } catch (ExecutionException | java.util.concurrent.CancellationException exception) {
            return failed(SemanticStatus.UNAVAILABLE, false);
        } finally {
            task.cancel(true);
            executor.remove(task);
        }
    }

    private ChatOutcome requestChat(ChatRequest request) {
        try {
            return inference.post().uri("/api/chat").contentType(MediaType.APPLICATION_JSON).body(request)
                    .exchange((sent, response) -> {
                        int status = response.getStatusCode().value();
                        if (!response.getStatusCode().is2xxSuccessful()) {
                            return failed(status == 429 ? SemanticStatus.OVERLOADED : SemanticStatus.UNAVAILABLE,
                                    status == 502 || status == 503 || status == 504);
                        }
                        JsonNode body = read(response.getBody(), MAX_CHAT_BYTES);
                        var message = body.path("message");
                        if (!body.path("done").isBoolean() || !body.path("done").booleanValue()
                                || !"stop".equals(body.path("done_reason").textValue())
                                || !"assistant".equals(message.path("role").textValue())
                                || !message.path("content").isTextual()) {
                            return failed(SemanticStatus.INVALID_RESPONSE, false);
                        }
                        return new ChatOutcome(SemanticStatus.COMPLETED, message.path("content").textValue(),
                                nonnegativeLong(body.path("load_duration")), nonnegativeLong(body.path("total_duration")),
                                false);
                    });
        } catch (RestClientException exception) {
            boolean timedOut = hasTimeout(exception);
            return failed(timedOut ? SemanticStatus.TIMEOUT : SemanticStatus.UNAVAILABLE, true);
        }
    }

    public ModelAvailability availability() {
        JsonNode models = probe("/api/tags").path("models");
        if (!models.isArray()) {
            return new ModelAvailability(false, false, null);
        }
        JsonNode model = configuredModel(models);
        return new ModelAvailability(true, !model.isMissingNode(), model.path("digest").textValue());
    }

    public ModelResources loadedModelResources() {
        var model = configuredModel(probe("/api/ps").path("models"));
        return new ModelResources(nonnegativeLong(model.path("size")), nonnegativeLong(model.path("size_vram")));
    }

    private JsonNode configuredModel(JsonNode models) {
        String name = properties.model();
        if (!name.substring(name.lastIndexOf('/') + 1).contains(":")) {
            name += ":latest";
        }
        for (JsonNode model : models) {
            if (name.equals(model.path("model").textValue()) || name.equals(model.path("name").textValue())) {
                return model;
            }
        }
        return mapper.missingNode();
    }

    private JsonNode probe(String path) {
        try {
            return probe.get().uri(path).exchange((request, response) -> response.getStatusCode().is2xxSuccessful()
                    ? read(response.getBody(), MAX_PROBE_BYTES) : mapper.missingNode());
        } catch (RestClientException exception) {
            return mapper.missingNode();
        }
    }

    private JsonNode read(java.io.InputStream input, int limit) throws IOException {
        byte[] bytes = input.readNBytes(limit + 1);
        if (bytes.length > limit) {
            return mapper.missingNode();
        }
        try {
            JsonNode node = mapper.readTree(bytes);
            return node == null ? mapper.missingNode() : node;
        } catch (com.fasterxml.jackson.core.JsonProcessingException exception) {
            return mapper.missingNode();
        }
    }

    private Long nonnegativeLong(JsonNode node) {
        return node.isIntegralNumber() && node.canConvertToLong() && node.longValue() >= 0 ? node.longValue() : null;
    }

    private boolean hasTimeout(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof HttpTimeoutException || cause instanceof SocketTimeoutException) {
                return true;
            }
        }
        return false;
    }

    private ChatOutcome failed(SemanticStatus status, boolean retryable) {
        return new ChatOutcome(status, null, null, null, retryable);
    }

    @PreDestroy
    void close() {
        executor.shutdownNow().forEach(task -> ((Future<?>) task).cancel(false));
        transport.shutdownNow();
    }

    record ChatOutcome(SemanticStatus status, String content, Long loadNanos, Long totalNanos, boolean retryable) {}
    public record ModelAvailability(boolean ollamaAvailable, boolean modelAvailable, String modelDigest) {}
    public record ModelResources(Long modelBytes, Long modelVramBytes) {}
}
