package com.voiceguard.semantic;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import java.net.URI;
import java.time.Duration;
import java.util.Set;

@Validated
@ConfigurationProperties("voiceguard.semantic")
public record SemanticAnalysisProperties(
        @DefaultValue("false") boolean enabled,
        @DefaultValue("http://localhost:11434") URI baseUrl,
        @NotBlank @DefaultValue("qwen2.5:1.5b") String model,
        @DefaultValue("2s") Duration connectionTimeout,
        @DefaultValue("45s") Duration requestTimeout,
        @Min(1) @Max(16) @DefaultValue("1") int maxConcurrentRequests,
        @Min(1) @Max(100_000) @DefaultValue("8000") int maxTranscriptChars,
        @Min(1024) @Max(32768) @DefaultValue("4096") int maxContextTokens,
        @Min(32) @Max(2048) @DefaultValue("384") int maxGeneratedTokens,
        @NotNull @DefaultValue("ALL_CALLS") SemanticRoutingStrategy routingStrategy,
        @DecimalMin("0.0") @DecimalMax("1.0") @DefaultValue("0") double temperature,
        @Min(0) @Max(2) @DefaultValue("0") int retryLimit
) {
    public SemanticAnalysisProperties {
        if (!Set.of("http", "https").contains(baseUrl.getScheme() == null ? "" : baseUrl.getScheme())
                || baseUrl.getHost() == null || baseUrl.getUserInfo() != null || baseUrl.getQuery() != null
                || baseUrl.getFragment() != null || !Set.of("", "/").contains(baseUrl.getPath())) {
            throw new IllegalArgumentException("Ollama base URL must be an HTTP(S) origin without credentials");
        }
        if (connectionTimeout.toMillis() < 1 || connectionTimeout.compareTo(Duration.ofSeconds(30)) > 0
                || requestTimeout.toMillis() < 1 || requestTimeout.compareTo(Duration.ofMinutes(2)) > 0
                || maxGeneratedTokens + SemanticPromptBuilder.TEMPLATE_RESERVE_TOKENS >= maxContextTokens
                || !Double.isFinite(temperature)) {
            throw new IllegalArgumentException("Invalid semantic timeout, temperature or context budget");
        }
    }
}
