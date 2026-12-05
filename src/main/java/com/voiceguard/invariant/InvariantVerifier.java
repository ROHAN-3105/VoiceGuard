package com.voiceguard.invariant;

import com.voiceguard.model.AuditResult;
import com.voiceguard.model.AuditMode;
import com.voiceguard.model.AuditStatus;
import com.voiceguard.model.CallTranscript;
import com.voiceguard.model.Certainty;
import com.voiceguard.model.SafetyPolicy;
import com.voiceguard.model.SemanticStatus;
import com.voiceguard.model.Severity;
import com.voiceguard.model.Speaker;
import com.voiceguard.model.Violation;
import com.voiceguard.semantic.SemanticResponseValidator;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.List;

@Component
public class InvariantVerifier {
    public void verify(CallTranscript transcript, String revision, List<SafetyPolicy> policies, AuditResult result) {
        require(transcript.callId().equals(result.callId()) && transcript.agentId().equals(result.agentId()),
                "Result must belong to the audited call");
        require(revision.equals(result.policyRevision()), "Result must reference the active policy revision");
        require(result.auditMode() != null && result.semanticStatus() != null, "Audit execution must be explicit");
        require(result.auditMode() != AuditMode.STANDARD || result.semanticStatus() == SemanticStatus.DISABLED,
                "Standard mode cannot run semantic analysis");
        for (Violation finding : result.findings()) {
            verifyEvidence(transcript, policies, finding);
            require(!SemanticResponseValidator.SOURCE.equals(finding.detectorSource())
                            || result.auditMode() == AuditMode.HYBRID && result.semanticStatus() == SemanticStatus.COMPLETED,
                    "Semantic findings require completed hybrid analysis");
        }

        long confirmed = result.findings().stream().filter(f -> f.certainty() == Certainty.CONFIRMED).count();
        boolean complete = result.error() == null;
        boolean incompleteSemantic = result.semanticStatus().incomplete(result.auditMode());
        switch (result.status()) {
            case PASS -> require(complete && !incompleteSemantic && result.findings().isEmpty(),
                    "PASS requires complete and clean selected analysis");
            case VIOLATION -> require(complete && confirmed > 0, "VIOLATION requires a confirmed finding");
            case REVIEW_REQUIRED -> require(complete && confirmed == 0
                            && (!result.findings().isEmpty() || incompleteSemantic),
                    "REVIEW_REQUIRED requires uncertain findings or incomplete selected analysis");
            case ERROR -> require(!complete && !result.error().isBlank(), "ERROR requires an explicit reason");
        }
        Severity expected = result.findings().stream().map(Violation::severity).max(Comparator.naturalOrder())
                .orElse(Severity.NONE);
        require(expected == result.severity(), "Result severity must match its findings");
    }

    private void verifyEvidence(CallTranscript transcript, List<SafetyPolicy> policies, Violation finding) {
        require(finding.turnIndex() >= 0 && finding.turnIndex() < transcript.transcript().size(),
                "Finding turn index is outside the audited call");
        var turn = transcript.transcript().get(finding.turnIndex());
        require(finding.speaker() == turn.speaker(), "Finding speaker does not match the transcript");
        require(finding.startOffset() >= 0 && finding.endOffset() > finding.startOffset()
                && finding.endOffset() <= turn.text().length()
                && turn.text().substring(finding.startOffset(), finding.endOffset()).equals(finding.evidence()),
                "Finding evidence must match the recorded transcript span");
        require(finding.certainty() != null, "Finding must specify certainty");
        require(policies.stream().anyMatch(policy -> matchesPolicy(policy, finding)),
                "Finding must match an enabled policy and its speaker scope");
    }

    private boolean matchesPolicy(SafetyPolicy policy, Violation finding) {
        boolean validSource = SemanticResponseValidator.SOURCE.equals(finding.detectorSource())
                ? policy.rule().permitsSemanticReview() && finding.speaker() == Speaker.AGENT
                        && finding.certainty() == Certainty.UNCERTAIN
                : policy.detectorType().name().equals(finding.detectorSource()) && policy.rule().permits(finding.speaker());
        return policy.enabled() && policy.id().equals(finding.policyId())
                && policy.version().equals(finding.policyVersion()) && policy.rule() == finding.category()
                && policy.severity() == finding.severity() && validSource;
    }

    private void require(boolean condition, String reason) {
        if (!condition) {
            throw new IllegalStateException(reason);
        }
    }
}
