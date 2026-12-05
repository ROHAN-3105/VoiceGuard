package com.voiceguard.batch;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("voiceguard.batch")
public record BatchLimits(
        @Min(1) @Max(16777216) int maxBytes,
        @Min(1) @Max(10000) int maxCalls,
        @Min(1) @Max(500) int maxTurns,
        @Min(1) @Max(4000) int maxTextLength,
        @Min(1) @Max(32) int maxActiveJobs,
        @Min(1) @Max(64) int maxRetainedJobs,
        @Min(1) @Max(64) int workers,
        @Min(1) @Max(256) int queueCapacity
) {}
