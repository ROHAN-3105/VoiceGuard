package com.voiceguard.semantic;

import com.voiceguard.model.AuditResult.SemanticTiming;
import com.voiceguard.model.SemanticStatus;
import com.voiceguard.model.Violation;

import java.util.List;

public record SemanticAnalysisResult(SemanticStatus status, List<Violation> findings, SemanticTiming timing) {
    public SemanticAnalysisResult {
        findings = List.copyOf(findings);
    }

    public static SemanticAnalysisResult skipped(SemanticStatus status) {
        return new SemanticAnalysisResult(status, List.of(), null);
    }
}
