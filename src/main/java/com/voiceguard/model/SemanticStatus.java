package com.voiceguard.model;

public enum SemanticStatus {
    DISABLED, NOT_SELECTED, COMPLETED, TIMEOUT, UNAVAILABLE, INVALID_RESPONSE,
    INPUT_LIMIT_EXCEEDED, OVERLOADED, INTERRUPTED, PIPELINE_ERROR;

    public boolean incomplete(AuditMode mode) {
        return mode == AuditMode.HYBRID && this != COMPLETED && this != NOT_SELECTED;
    }
}
