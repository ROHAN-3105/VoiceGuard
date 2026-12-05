package com.voiceguard.engine;

import com.voiceguard.model.AuditResult;
import com.voiceguard.model.AuditMode;
import com.voiceguard.model.AuditStatus;
import com.voiceguard.model.CallTranscript;
import com.voiceguard.model.Certainty;
import com.voiceguard.model.Severity;
import com.voiceguard.model.SemanticStatus;
import com.voiceguard.model.Violation;
import com.voiceguard.semantic.SemanticAnalysisResult;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.List;

@Component
public class DecisionEngine {
    private static final Comparator<Violation> EVIDENCE_ORDER = Comparator.comparingInt(Violation::turnIndex)
            .thenComparingInt(Violation::startOffset).thenComparing(Violation::policyId);

    public AuditResult decide(CallTranscript transcript, String revision, List<Violation> findings) {
        return decide(transcript, revision, findings, AuditMode.STANDARD,
                SemanticAnalysisResult.skipped(SemanticStatus.DISABLED));
    }

    public AuditResult decide(CallTranscript transcript, String revision, List<Violation> findings,
                              AuditMode mode, SemanticAnalysisResult semantic) {
        AuditStatus status;
        if (findings.isEmpty()) {
            status = semantic.status().incomplete(mode) ? AuditStatus.REVIEW_REQUIRED : AuditStatus.PASS;
        } else if (findings.stream().anyMatch(finding -> finding.certainty() == Certainty.CONFIRMED)) {
            status = AuditStatus.VIOLATION;
        } else {
            status = AuditStatus.REVIEW_REQUIRED;
        }
        Severity severity = findings.stream().map(Violation::severity).max(Comparator.naturalOrder())
                .orElse(Severity.NONE);
        return new AuditResult(transcript.callId(), transcript.agentId(), revision, status, severity,
                findings.stream().sorted(EVIDENCE_ORDER).toList(), null, mode, semantic.status(), semantic.timing());
    }

    public AuditResult failure(CallTranscript transcript, String revision) {
        return failure(transcript, revision, AuditMode.STANDARD);
    }

    public AuditResult failure(CallTranscript transcript, String revision, AuditMode mode) {
        return new AuditResult(transcript.callId(), transcript.agentId(), revision, AuditStatus.ERROR,
                Severity.NONE, List.of(), "AUDIT_FAILED", mode,
                mode == AuditMode.STANDARD ? SemanticStatus.DISABLED : SemanticStatus.PIPELINE_ERROR, null);
    }
}
