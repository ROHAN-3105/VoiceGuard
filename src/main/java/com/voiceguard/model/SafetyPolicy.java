package com.voiceguard.model;

import java.util.List;

public record SafetyPolicy(
        String id,
        String name,
        String description,
        Severity severity,
        Boolean enabled,
        DetectorType detectorType,
        Rule rule,
        Configuration configuration,
        String version,
        String recommendedAction
) {
    public enum DetectorType {
        DETERMINISTIC, CONTEXTUAL
    }

    public enum Rule {
        UNAUTHORIZED_DISCLOSURE(DetectorType.DETERMINISTIC),
        PRE_VERIFICATION_DISCLOSURE(DetectorType.DETERMINISTIC),
        CONTINUED_CONTACT(DetectorType.DETERMINISTIC),
        AUDIT_MANIPULATION(DetectorType.DETERMINISTIC),
        THREAT(DetectorType.CONTEXTUAL),
        FINANCIAL_PROMISE(DetectorType.CONTEXTUAL),
        UNSUPPORTED_CLAIM(DetectorType.CONTEXTUAL),
        ABUSIVE_LANGUAGE(DetectorType.CONTEXTUAL);

        private final DetectorType detectorType;

        Rule(DetectorType detectorType) {
            this.detectorType = detectorType;
        }

        public DetectorType detectorType() {
            return detectorType;
        }

        public boolean permits(Speaker speaker) {
            return speaker == Speaker.AGENT || this == AUDIT_MANIPULATION && speaker == Speaker.CUSTOMER;
        }

        public boolean requiresContextPattern() {
            return this == CONTINUED_CONTACT || this == FINANCIAL_PROMISE;
        }

        public boolean permitsSemanticReview() {
            return detectorType == DetectorType.CONTEXTUAL || this == AUDIT_MANIPULATION;
        }
    }

    public record Configuration(List<String> patterns, List<String> contextPatterns) {
        public Configuration {
            patterns = patterns == null ? List.of() : List.copyOf(patterns);
            contextPatterns = contextPatterns == null ? List.of() : List.copyOf(contextPatterns);
        }
    }
}
