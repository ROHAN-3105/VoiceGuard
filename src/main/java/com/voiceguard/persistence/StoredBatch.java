package com.voiceguard.persistence;

import com.voiceguard.batch.AuditBatchService.JobStatus;
import com.voiceguard.model.AuditMode;
import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "batch_jobs")
class StoredBatch {
    @Id
    String id;
    @Enumerated(EnumType.STRING)
    AuditMode auditMode;
    @Column(name = "job_status") @Enumerated(EnumType.STRING)
    JobStatus status;
    int totalItems;
    String idempotencyKey;
    String requestHash;
    Instant createdAt;
    Instant startedAt;
    Instant endedAt;
    Instant updatedAt;

    protected StoredBatch() {}

    StoredBatch(UUID id, AuditMode mode, int totalItems, String key, String requestHash, Instant now) {
        this.id = id.toString();
        auditMode = mode;
        this.totalItems = totalItems;
        idempotencyKey = key;
        this.requestHash = requestHash;
        status = JobStatus.QUEUED;
        createdAt = now;
        updatedAt = now;
    }
}
