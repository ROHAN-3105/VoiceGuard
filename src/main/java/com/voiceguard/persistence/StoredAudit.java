package com.voiceguard.persistence;

import com.voiceguard.model.*;
import jakarta.persistence.*;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "audit_results")
class StoredAudit {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "call_key")
    StoredCall call;
    String policyRevision;
    String executionKey;
    @Enumerated(EnumType.STRING)
    AuditMode auditMode;
    @Column(name = "audit_status") @Enumerated(EnumType.STRING)
    AuditStatus status;
    @Enumerated(EnumType.STRING)
    Severity severity;
    @Enumerated(EnumType.STRING)
    SemanticStatus semanticStatus;
    Long semanticWallNs;
    Long semanticLoadNs;
    Long semanticTotalNs;
    Integer semanticAttempts;
    String errorCode;
    Instant createdAt;

    @OneToMany(mappedBy = "audit", cascade = CascadeType.PERSIST)
    @OrderBy("position ASC")
    private List<StoredFinding> findings = new ArrayList<>();

    protected StoredAudit() {}

    StoredAudit(StoredCall call, String executionKey, AuditResult result, Instant now) {
        this.call = call;
        this.executionKey = executionKey;
        policyRevision = result.policyRevision();
        auditMode = result.auditMode();
        status = result.status();
        severity = result.severity();
        semanticStatus = result.semanticStatus();
        errorCode = result.error();
        createdAt = now;
        if (result.semanticTiming() != null) {
            semanticWallNs = result.semanticTiming().wallNanos();
            semanticLoadNs = result.semanticTiming().loadNanos();
            semanticTotalNs = result.semanticTiming().ollamaTotalNanos();
            semanticAttempts = result.semanticTiming().attempts();
        }
        for (Violation finding : result.findings()) {
            findings.add(new StoredFinding(this, findings.size(), finding));
        }
    }

    AuditResult result() {
        StoredCall source = (StoredCall) org.hibernate.Hibernate.unproxy(call);
        var timing = semanticWallNs == null ? null
                : new AuditResult.SemanticTiming(semanticWallNs, semanticLoadNs, semanticTotalNs, semanticAttempts);
        return new AuditResult(source.callId, source.agentId, policyRevision, status, severity,
                findings.stream().map(StoredFinding::value).toList(), errorCode, auditMode, semanticStatus, timing);
    }
}
