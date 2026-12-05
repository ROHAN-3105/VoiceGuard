package com.voiceguard.persistence;

import jakarta.persistence.*;

import java.time.Instant;

@Entity
@Table(name = "review_cases")
class ReviewCase {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;
    @OneToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "audit_id")
    StoredAudit audit;
    @Column(name = "case_status") @Enumerated(EnumType.STRING)
    ReviewStatus status;
    @Enumerated(EnumType.STRING)
    ReviewResolution resolution;
    @Version @Column(name = "row_version")
    long version;
    Instant createdAt;
    Instant updatedAt;

    protected ReviewCase() {}

    ReviewCase(StoredAudit audit, Instant now) {
        this.audit = audit;
        status = ReviewStatus.OPEN;
        createdAt = now;
        updatedAt = now;
    }
}
