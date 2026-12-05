package com.voiceguard.persistence;

import jakarta.persistence.*;

import java.time.Instant;

@Entity
@Table(name = "review_history")
class ReviewHistory {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "review_id")
    ReviewCase review;
    @Column(name = "case_status") @Enumerated(EnumType.STRING)
    ReviewStatus status;
    @Enumerated(EnumType.STRING)
    ReviewResolution resolution;
    String reviewer;
    String note;
    Instant createdAt;

    protected ReviewHistory() {}

    ReviewHistory(ReviewCase review, String reviewer, String note, Instant now) {
        this.review = review;
        status = review.status;
        resolution = review.resolution;
        this.reviewer = reviewer;
        this.note = note;
        createdAt = now;
    }
}
