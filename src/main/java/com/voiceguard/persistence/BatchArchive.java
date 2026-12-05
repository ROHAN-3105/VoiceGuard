package com.voiceguard.persistence;

import com.voiceguard.batch.AuditBatchService.Item;
import com.voiceguard.batch.AuditBatchService.ItemStatus;
import com.voiceguard.batch.AuditBatchService.JobStatus;
import com.voiceguard.batch.AuditBatchService.Page;
import com.voiceguard.batch.AuditBatchService.Summary;
import com.voiceguard.model.AuditMode;
import com.voiceguard.model.AuditStatus;
import com.voiceguard.model.SemanticStatus;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Repository
@ConditionalOnProperty(name = "voiceguard.persistence.enabled", havingValue = "true")
public class BatchArchive {
    private static final List<JobStatus> ACTIVE = List.of(JobStatus.QUEUED, JobStatus.RUNNING);
    private final EntityManager em;

    public BatchArchive(EntityManager em) {
        this.em = em;
    }

    @Transactional(readOnly = true)
    public Summary existing(String key, String requestHash) {
        if (key == null) {
            return null;
        }
        return em.createQuery("from StoredBatch b where b.idempotencyKey = :key", StoredBatch.class)
                .setParameter("key", key).setMaxResults(1).getResultList().stream().findFirst().map(batch -> {
                    if (!batch.requestHash.equals(requestHash)) {
                        throw new PersistenceFailure(HttpStatus.CONFLICT, "IDEMPOTENCY_CONFLICT",
                                "This idempotency key already belongs to another batch request.");
                    }
                    return summarize(batch);
                }).orElse(null);
    }

    @Transactional
    public void create(UUID id, AuditMode mode, String key, String requestHash, List<Admission> items) {
        var now = Instant.now();
        var batch = new StoredBatch(id, mode, items.size(), key, requestHash, now);
        em.persist(batch);
        for (Admission item : items) {
            em.persist(new StoredBatchItem(batch, item.index(), item.callId(), item.rejection(), now));
        }
    }

    @Transactional
    public void start(UUID id) {
        var batch = job(id, LockModeType.PESSIMISTIC_WRITE);
        batch.startedAt = Instant.now();
        batch.updatedAt = batch.startedAt;
        batch.status = JobStatus.RUNNING;
    }

    void attach(UUID id, int position, StoredAudit audit) {
        var item = item(id, position);
        if (item.status != StoredBatchItem.Status.PENDING) {
            throw new IllegalStateException("Batch item already has an outcome");
        }
        item.audit = audit;
        item.status = audit.status == AuditStatus.ERROR ? StoredBatchItem.Status.FAILED : StoredBatchItem.Status.COMPLETED;
        item.errorCode = audit.status == AuditStatus.ERROR ? "AUDIT_FAILED" : null;
        item.updatedAt = Instant.now();
    }

    @Transactional
    public void fail(UUID id, int position, ItemStatus status, String code) {
        var item = item(id, position);
        if (item.status == StoredBatchItem.Status.PENDING) {
            item.status = StoredBatchItem.Status.valueOf(status.name());
            item.errorCode = code;
            item.updatedAt = Instant.now();
        }
    }

    @Transactional
    public void finish(UUID id, String reason) {
        finish(job(id, LockModeType.PESSIMISTIC_WRITE), reason);
    }

    @Transactional
    public void recoverInterrupted() {
        var interrupted = em.createQuery("from StoredBatch b where b.status in :active", StoredBatch.class)
                .setParameter("active", ACTIVE).setLockMode(LockModeType.PESSIMISTIC_WRITE).getResultList();
        interrupted.forEach(batch -> finish(batch, "BATCH_INTERRUPTED"));
    }

    private void finish(StoredBatch batch, String reason) {
        if (!ACTIVE.contains(batch.status)) {
            return;
        }
        var now = Instant.now();
        em.createQuery("""
                update StoredBatchItem i set i.status = :failed, i.errorCode = :reason, i.updatedAt = :now
                where i.batch.id = :id and i.status = :pending
                """).setParameter("failed", StoredBatchItem.Status.FAILED).setParameter("reason", reason)
                .setParameter("now", now).setParameter("id", batch.id)
                .setParameter("pending", StoredBatchItem.Status.PENDING).executeUpdate();
        var summary = summarize(batch);
        batch.status = summary.completedCalls() == 0 ? JobStatus.FAILED
                : summary.failedCalls() + summary.rejectedCalls() > 0
                        ? JobStatus.COMPLETED_WITH_ERRORS : JobStatus.COMPLETED;
        batch.endedAt = now;
        batch.updatedAt = now;
    }

    @Transactional(readOnly = true)
    public Summary status(UUID id) {
        return summarize(job(id, LockModeType.NONE));
    }

    @Transactional(readOnly = true)
    public Page page(UUID id, int page, int size) {
        var batch = job(id, LockModeType.NONE);
        long first = (long) page * size;
        var items = em.createQuery("""
                select i from StoredBatchItem i left join fetch i.audit a left join fetch a.call
                where i.batch.id = :id and i.position >= :first and i.position < :end and i.status <> :pending
                order by i.position
                """, StoredBatchItem.class).setParameter("id", batch.id)
                .setParameter("first", (int) Math.min(first, batch.totalItems))
                .setParameter("end", (int) Math.min(first + size, batch.totalItems))
                .setParameter("pending", StoredBatchItem.Status.PENDING).getResultList().stream()
                .map(item -> new Item(item.position, item.submittedCallId, ItemStatus.valueOf(item.status.name()),
                        item.audit == null ? null : item.audit.result(), item.errorCode,
                        item.audit == null ? null : item.audit.id)).toList();
        return new Page(id, page, size, batch.totalItems, items);
    }

    private StoredBatch job(UUID id, LockModeType lock) {
        var batch = em.find(StoredBatch.class, id.toString(), lock);
        if (batch == null) {
            throw new PersistenceFailure(HttpStatus.NOT_FOUND, "BATCH_NOT_FOUND", "Batch is unknown.");
        }
        return batch;
    }

    private StoredBatchItem item(UUID id, int position) {
        return em.createQuery("from StoredBatchItem i where i.batch.id = :id and i.position = :position",
                StoredBatchItem.class).setParameter("id", id.toString()).setParameter("position", position)
                .setLockMode(LockModeType.PESSIMISTIC_WRITE).getSingleResult();
    }

    private Summary summarize(StoredBatch batch) {
        var groups = em.createQuery("""
                select i.status, a.status, a.semanticStatus, count(i)
                from StoredBatchItem i left join i.audit a where i.batch.id = :id
                group by i.status, a.status, a.semanticStatus
                """, Object[].class).setParameter("id", batch.id).getResultList();
        int rejected = 0, completed = 0, failed = 0, passed = 0, violations = 0, review = 0, incomplete = 0;
        for (Object[] group : groups) {
            int count = Math.toIntExact((Long) group[3]);
            switch ((StoredBatchItem.Status) group[0]) {
                case REJECTED -> rejected += count;
                case FAILED -> failed += count;
                case COMPLETED -> {
                    completed += count;
                    switch ((AuditStatus) group[1]) {
                        case PASS -> passed += count;
                        case VIOLATION -> violations += count;
                        case REVIEW_REQUIRED -> review += count;
                        case ERROR -> throw new IllegalStateException("Failed audit counted as complete");
                    }
                }
                case PENDING -> { }
            }
            if (group[2] instanceof SemanticStatus semantic && semantic.incomplete(batch.auditMode)) {
                incomplete += count;
            }
        }
        Instant until = batch.endedAt == null ? Instant.now() : batch.endedAt;
        long duration = batch.startedAt == null ? 0 : Math.max(0, Duration.between(batch.startedAt, until).toMillis());
        return new Summary(UUID.fromString(batch.id), batch.status, batch.totalItems, batch.totalItems - rejected,
                rejected, completed, failed, passed, violations, review,
                (rejected + completed + failed) * 100 / batch.totalItems, duration, batch.auditMode, incomplete);
    }

    public record Admission(int index, String callId, String rejection) {}
}
