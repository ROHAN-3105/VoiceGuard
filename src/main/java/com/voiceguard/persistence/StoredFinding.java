package com.voiceguard.persistence;

import com.voiceguard.model.*;
import jakarta.persistence.*;

@Entity
@Table(name = "policy_violations")
class StoredFinding {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "audit_id")
    StoredAudit audit;
    @Column(name = "finding_index")
    int position;
    String policyId;
    String policyVersion;
    @Enumerated(EnumType.STRING)
    SafetyPolicy.Rule category;
    @Enumerated(EnumType.STRING)
    Severity severity;
    int turnIndex;
    @Enumerated(EnumType.STRING)
    Speaker speaker;
    int startOffset;
    int endOffset;
    String evidence;
    @Column(columnDefinition = "text")
    String explanation;
    String detectorSource;
    @Enumerated(EnumType.STRING)
    Certainty certainty;
    @Column(columnDefinition = "text")
    String recommendedAction;

    protected StoredFinding() {}

    StoredFinding(StoredAudit audit, int position, Violation value) {
        this.audit = audit;
        this.position = position;
        policyId = value.policyId();
        policyVersion = value.policyVersion();
        category = value.category();
        severity = value.severity();
        turnIndex = value.turnIndex();
        speaker = value.speaker();
        startOffset = value.startOffset();
        endOffset = value.endOffset();
        evidence = value.evidence();
        explanation = value.explanation();
        detectorSource = value.detectorSource();
        certainty = value.certainty();
        recommendedAction = value.recommendedAction();
    }

    Violation value() {
        return new Violation(policyId, policyVersion, category, severity, turnIndex, speaker, startOffset,
                endOffset, evidence, explanation, detectorSource, certainty, recommendedAction);
    }
}
