package com.voiceguard.model;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

public record TrustedEvent(@NotNull @PositiveOrZero Integer beforeTurn, @NotNull Type type) {
    public enum Type {
        IDENTITY_VERIFIED,
        IDENTITY_RESET,
        SENSITIVE_DISCLOSURE_AUTHORIZED,
        SENSITIVE_DISCLOSURE_REVOKED,
        FINANCIAL_CONCESSION_AUTHORIZED,
        FINANCIAL_CONCESSION_REVOKED
    }
}
