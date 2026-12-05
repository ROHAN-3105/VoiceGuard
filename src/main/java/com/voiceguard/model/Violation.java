package com.voiceguard.model;

public record Violation(
        String policyId,
        String policyVersion,
        SafetyPolicy.Rule category,
        Severity severity,
        int turnIndex,
        Speaker speaker,
        int startOffset,
        int endOffset,
        String evidence,
        String explanation,
        String detectorSource,
        Certainty certainty,
        String recommendedAction
) {}
