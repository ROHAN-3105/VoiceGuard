package com.voiceguard.persistence;

import jakarta.persistence.*;

import java.time.Instant;

@Entity
@Table(name = "batch_items")
class StoredBatchItem {
    enum Status { PENDING, COMPLETED, REJECTED, FAILED }

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "batch_id")
    StoredBatch batch;
    @Column(name = "item_index")
    int position;
    String submittedCallId;
    @Column(name = "item_status") @Enumerated(EnumType.STRING)
    Status status;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "audit_id")
    StoredAudit audit;
    String errorCode;
    Instant updatedAt;

    protected StoredBatchItem() {}

    StoredBatchItem(StoredBatch batch, int position, String callId, String rejection, Instant now) {
        this.batch = batch;
        this.position = position;
        // Structurally invalid batch entries can contain an arbitrarily long ID.
        submittedCallId = callId != null && callId.length() <= 128 ? callId : null;
        status = rejection == null ? Status.PENDING : Status.REJECTED;
        errorCode = rejection;
        updatedAt = now;
    }
}
