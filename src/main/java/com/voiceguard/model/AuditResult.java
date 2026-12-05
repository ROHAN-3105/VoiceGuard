package com.voiceguard.model;

import java.util.List;

public record AuditResult(
        String callId,
        String agentId,
        String policyRevision,
        AuditStatus status,
        Severity severity,
        List<Violation> findings,
        String error,
        AuditMode auditMode,
        SemanticStatus semanticStatus,
        SemanticTiming semanticTiming
) {
    public AuditResult {
        findings = List.copyOf(findings);
    }

    public AuditResult(String callId, String agentId, String policyRevision, AuditStatus status,
                       Severity severity, List<Violation> findings, String error) {
        this(callId, agentId, policyRevision, status, severity, findings, error,
                AuditMode.STANDARD, SemanticStatus.DISABLED, null);
    }

    public record SemanticTiming(long wallNanos, Long loadNanos, Long ollamaTotalNanos, int attempts) {}
}
