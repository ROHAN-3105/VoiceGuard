CREATE TABLE calls (
    call_key VARCHAR(64) PRIMARY KEY,
    call_id VARCHAR(128) NOT NULL,
    agent_id VARCHAR(128) NOT NULL,
    content_hash VARCHAR(64) NOT NULL,
    conversation_epoch BIGINT NOT NULL,
    conversation_nano INT NOT NULL CHECK (conversation_nano BETWEEN 0 AND 999999999),
    trusted_events TEXT,
    created_at DATETIME(6) NOT NULL
);
CREATE INDEX ix_calls_agent ON calls(agent_id, created_at);
CREATE INDEX ix_calls_created ON calls(created_at, call_key);

CREATE TABLE conversation_turns (
    call_key VARCHAR(64) NOT NULL,
    turn_index INT NOT NULL CHECK (turn_index >= 0),
    speaker VARCHAR(16) NOT NULL CHECK (speaker IN ('AGENT', 'CUSTOMER')),
    utterance VARCHAR(4000) NOT NULL,
    PRIMARY KEY (call_key, turn_index),
    CONSTRAINT fk_turn_call FOREIGN KEY (call_key) REFERENCES calls(call_key)
);

CREATE TABLE audit_results (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    call_key VARCHAR(64) NOT NULL,
    policy_revision VARCHAR(80) NOT NULL,
    audit_mode VARCHAR(16) NOT NULL CHECK (audit_mode IN ('STANDARD', 'HYBRID')),
    execution_key VARCHAR(64),
    audit_status VARCHAR(24) NOT NULL CHECK (audit_status IN ('PASS','VIOLATION','REVIEW_REQUIRED','ERROR')),
    severity VARCHAR(16) NOT NULL CHECK (severity IN ('NONE','LOW','MEDIUM','HIGH','CRITICAL')),
    semantic_status VARCHAR(32) NOT NULL,
    semantic_wall_ns BIGINT,
    semantic_load_ns BIGINT,
    semantic_total_ns BIGINT,
    semantic_attempts INT,
    error_code VARCHAR(64),
    created_at DATETIME(6) NOT NULL,
    CONSTRAINT fk_audit_call FOREIGN KEY (call_key) REFERENCES calls(call_key),
    CONSTRAINT uq_reusable_audit UNIQUE (call_key, policy_revision, audit_mode, execution_key)
);
CREATE INDEX ix_audit_created ON audit_results(created_at, id);
CREATE INDEX ix_audit_status_date ON audit_results(audit_status, created_at);
CREATE INDEX ix_audit_mode_date ON audit_results(audit_mode, created_at);

CREATE TABLE policy_violations (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    audit_id BIGINT NOT NULL,
    finding_index INT NOT NULL,
    policy_id VARCHAR(32) NOT NULL,
    policy_version VARCHAR(128) NOT NULL,
    category VARCHAR(48) NOT NULL,
    severity VARCHAR(16) NOT NULL,
    turn_index INT NOT NULL CHECK (turn_index >= 0),
    speaker VARCHAR(16) NOT NULL,
    start_offset INT NOT NULL CHECK (start_offset >= 0),
    end_offset INT NOT NULL,
    evidence VARCHAR(4000) NOT NULL,
    explanation TEXT NOT NULL,
    detector_source VARCHAR(24) NOT NULL,
    certainty VARCHAR(16) NOT NULL CHECK (certainty IN ('CONFIRMED','UNCERTAIN')),
    recommended_action TEXT NOT NULL,
    CONSTRAINT ck_finding_span CHECK (end_offset > start_offset),
    CONSTRAINT fk_finding_audit FOREIGN KEY (audit_id) REFERENCES audit_results(id),
    CONSTRAINT uq_finding_order UNIQUE (audit_id, finding_index)
);
CREATE INDEX ix_finding_policy ON policy_violations(policy_id, audit_id);

CREATE TABLE batch_jobs (
    id VARCHAR(36) PRIMARY KEY,
    audit_mode VARCHAR(16) NOT NULL,
    job_status VARCHAR(32) NOT NULL CHECK (job_status IN
        ('QUEUED','RUNNING','COMPLETED','COMPLETED_WITH_ERRORS','FAILED')),
    total_items INT NOT NULL CHECK (total_items > 0),
    idempotency_key VARCHAR(64) UNIQUE,
    request_hash VARCHAR(64) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    started_at DATETIME(6),
    ended_at DATETIME(6),
    updated_at DATETIME(6) NOT NULL
);
CREATE INDEX ix_batch_status ON batch_jobs(job_status);

CREATE TABLE batch_items (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    batch_id VARCHAR(36) NOT NULL,
    item_index INT NOT NULL CHECK (item_index >= 0),
    submitted_call_id VARCHAR(128),
    item_status VARCHAR(16) NOT NULL CHECK (item_status IN ('PENDING','COMPLETED','REJECTED','FAILED')),
    audit_id BIGINT,
    error_code VARCHAR(64),
    updated_at DATETIME(6) NOT NULL,
    CONSTRAINT fk_item_batch FOREIGN KEY (batch_id) REFERENCES batch_jobs(id),
    CONSTRAINT fk_item_audit FOREIGN KEY (audit_id) REFERENCES audit_results(id),
    CONSTRAINT uq_item_order UNIQUE (batch_id, item_index),
    CONSTRAINT ck_item_audit CHECK (item_status <> 'COMPLETED' OR audit_id IS NOT NULL)
);

CREATE TABLE review_cases (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    audit_id BIGINT NOT NULL UNIQUE,
    case_status VARCHAR(16) NOT NULL CHECK (case_status IN ('OPEN','IN_REVIEW','RESOLVED')),
    resolution VARCHAR(24),
    row_version BIGINT NOT NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    CONSTRAINT fk_review_audit FOREIGN KEY (audit_id) REFERENCES audit_results(id),
    CONSTRAINT ck_review_resolution CHECK (
        (case_status = 'RESOLVED' AND resolution IS NOT NULL) OR (case_status <> 'RESOLVED' AND resolution IS NULL))
);
CREATE INDEX ix_review_queue ON review_cases(case_status, created_at);

CREATE TABLE review_history (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    review_id BIGINT NOT NULL,
    case_status VARCHAR(16) NOT NULL,
    resolution VARCHAR(24),
    reviewer VARCHAR(128) NOT NULL,
    note VARCHAR(2000) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    CONSTRAINT fk_history_review FOREIGN KEY (review_id) REFERENCES review_cases(id)
);
CREATE INDEX ix_review_history ON review_history(review_id, id);
