package com.voiceguard.controller;

import com.voiceguard.semantic.OllamaClient;
import com.voiceguard.semantic.SemanticAnalysisProperties;
import com.voiceguard.semantic.SemanticRoutingStrategy;
import io.swagger.v3.oas.annotations.Operation;
import org.springframework.context.annotation.Lazy;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
public class SemanticController {
    private final SemanticAnalysisProperties properties;
    private final OllamaClient client;

    public SemanticController(SemanticAnalysisProperties properties, @Lazy OllamaClient client) {
        this.properties = properties;
        this.client = client;
    }

    @GetMapping("/api/semantic/status")
    @Operation(summary = "Check semantic configuration and local model availability",
            description = "Probes Ollama's model catalog without loading the model or submitting a transcript.")
    public Status status() {
        var availability = client.availability();
        int concurrency = properties.maxConcurrentRequests();
        return new Status(properties.enabled(), availability.ollamaAvailable(), properties.model(),
                availability.modelAvailable(), availability.modelDigest(), properties.routingStrategy(),
                List.of(SemanticRoutingStrategy.values()),
                new Limits(concurrency, concurrency, properties.maxTranscriptChars(), properties.maxContextTokens(),
                        properties.maxGeneratedTokens(), properties.connectionTimeout().toMillis(),
                        properties.requestTimeout().toMillis(), properties.temperature(), properties.retryLimit()));
    }

    public record Status(boolean enabled, boolean ollamaAvailable, String configuredModel, boolean modelAvailable,
                         String modelDigest, SemanticRoutingStrategy routingStrategy,
                         List<SemanticRoutingStrategy> supportedRoutingStrategies, Limits limits) {}

    public record Limits(int maxConcurrentRequests, int queueCapacity, int maxTranscriptChars, int maxContextTokens,
                         int maxGeneratedTokens, long connectionTimeoutMillis, long requestTimeoutMillis,
                         double temperature, int retryLimit) {}
}
