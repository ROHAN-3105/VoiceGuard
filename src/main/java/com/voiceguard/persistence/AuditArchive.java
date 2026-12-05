package com.voiceguard.persistence;

import com.voiceguard.model.AuditMode;
import com.voiceguard.model.AuditResult;
import com.voiceguard.model.AuditStatus;
import com.voiceguard.model.CallTranscript;
import com.voiceguard.model.SemanticStatus;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

@Repository
@ConditionalOnProperty(name = "voiceguard.persistence.enabled", havingValue = "true")
public class AuditArchive {
    private final EntityManager em;
    private final StoredAuditRepository audits;
    private final BatchArchive batches;

    AuditArchive(EntityManager em, StoredAuditRepository audits, BatchArchive batches) {
        this.em = em;
        this.audits = audits;
        this.batches = batches;
    }

    @Transactional
    public Saved replay(Identity identity, String revision, AuditMode mode, BatchSlot slot) {
        var call = em.find(StoredCall.class, identity.key());
        if (call == null) {
            return null;
        }
        verifyIdentity(identity, call);
        var existing = reusable(identity, revision, mode);
        return existing == null ? null : link(existing, slot);
    }

    @Transactional
    public Saved save(Identity identity, CallTranscript transcript, AuditResult result, BatchSlot slot) {
        var call = em.find(StoredCall.class, identity.key());
        var now = Instant.now();
        if (call == null) {
            call = new StoredCall(identity.key(), identity.contentHash(), transcript, identity.events(), now);
            em.persist(call);
            em.flush();
        } else {
            verifyIdentity(identity, call);
            em.lock(call, LockModeType.PESSIMISTIC_WRITE);
        }
        var existing = reusable(identity, result.policyRevision(), result.auditMode());
        if (existing != null) {
            return link(existing, slot);
        }
        String key = reusable(result) ? identity.executionKey() : null;
        var audit = new StoredAudit(call, key, result, now);
        em.persist(audit);
        if (result.status() == AuditStatus.REVIEW_REQUIRED) {
            var review = new ReviewCase(audit, now);
            em.persist(review);
            em.persist(new ReviewHistory(review, "SYSTEM", "Machine audit opened this case.", now));
        }
        return link(audit, slot);
    }

    private StoredAudit reusable(Identity identity, String revision, AuditMode mode) {
        return audits.findByCall_KeyAndPolicyRevisionAndAuditModeAndExecutionKey(identity.key(), revision, mode,
                identity.executionKey()).orElse(null);
    }

    private boolean reusable(AuditResult result) {
        return result.status() != AuditStatus.ERROR
                && (!result.semanticStatus().incomplete(result.auditMode())
                    || result.semanticStatus() == SemanticStatus.DISABLED
                    || result.semanticStatus() == SemanticStatus.INPUT_LIMIT_EXCEEDED);
    }

    private Saved link(StoredAudit audit, BatchSlot slot) {
        if (slot != null) {
            batches.attach(slot.batchId(), slot.index(), audit);
        }
        return new Saved(audit.id, audit.result());
    }

    private void verifyIdentity(Identity identity, StoredCall call) {
        if (!call.callId.equals(identity.callId()) || !call.contentHash.equals(identity.contentHash())) {
            throw new PersistenceFailure(HttpStatus.CONFLICT, "CALL_ID_CONFLICT",
                    "This call ID already belongs to a different conversation.");
        }
    }

    public record Identity(String key, String callId, String contentHash, String events, String executionKey) {}
    public record BatchSlot(UUID batchId, int index) {}
    public record Saved(Long auditId, AuditResult result) {}
}
