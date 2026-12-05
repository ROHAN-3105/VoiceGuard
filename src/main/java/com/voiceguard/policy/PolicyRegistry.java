package com.voiceguard.policy;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voiceguard.model.SafetyPolicy;
import com.voiceguard.model.Severity;
import org.springframework.stereotype.Component;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Comparator;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

@Component
public class PolicyRegistry {
    private final List<SafetyPolicy> policies;
    private final List<CompiledPolicy> enabled;
    private final String revision;

    public PolicyRegistry(PolicyLoader loader, ObjectMapper mapper) {
        var configured = loader.load();
        if (configured == null || configured.isEmpty()) {
            throw new IllegalStateException("At least one policy must be configured");
        }
        var ids = new HashSet<String>();
        var rules = new HashSet<SafetyPolicy.Rule>();
        for (SafetyPolicy policy : configured) {
            validate(policy);
            if (!ids.add(policy.id()) || !rules.add(policy.rule())) {
                throw new IllegalStateException("Duplicate policy ID or rule: " + policy.id());
            }
        }
        policies = configured.stream().sorted(Comparator.comparing(SafetyPolicy::id)).toList();
        enabled = policies.stream().map(this::compile)
                .filter(compiled -> compiled.policy().enabled()).toList();
        if (enabled.isEmpty()) {
            throw new IllegalStateException("At least one policy must be enabled");
        }
        revision = revision(mapper);
    }

    public List<SafetyPolicy> policies() {
        return policies;
    }

    public List<CompiledPolicy> enabled(SafetyPolicy.DetectorType type) {
        return enabled.stream().filter(compiled -> compiled.policy().detectorType() == type).toList();
    }

    public String revision() {
        return revision;
    }

    public List<SafetyPolicy> semanticPolicies() {
        return policies.stream().filter(policy -> policy.enabled() && policy.rule().permitsSemanticReview()).toList();
    }

    private void validate(SafetyPolicy policy) {
        if (policy == null || policy.id() == null || !policy.id().matches("[A-Z][A-Z0-9-]{2,31}")
                || blank(policy.name()) || blank(policy.description()) || blank(policy.version())
                || blank(policy.recommendedAction()) || policy.enabled() == null || policy.severity() == null
                || policy.severity() == Severity.NONE || policy.rule() == null
                || policy.detectorType() != policy.rule().detectorType()
                || policy.configuration() == null || policy.configuration().patterns().isEmpty()
                || policy.rule().requiresContextPattern() && policy.configuration().contextPatterns().isEmpty()) {
            throw new IllegalStateException("Invalid policy definition: " + (policy == null ? "<null>" : policy.id()));
        }
    }

    private boolean blank(String value) {
        return value == null || value.isBlank();
    }

    private CompiledPolicy compile(SafetyPolicy policy) {
        try {
            return new CompiledPolicy(policy, compilePatterns(policy.configuration().patterns()),
                    compilePatterns(policy.configuration().contextPatterns()));
        } catch (PatternSyntaxException exception) {
            throw new IllegalStateException("Invalid pattern in policy " + policy.id(), exception);
        }
    }

    private List<Pattern> compilePatterns(List<String> expressions) {
        return expressions.stream().map(expression -> {
            if (expression.isBlank()) {
                throw new IllegalStateException("Policy pattern must be non-blank");
            }
            Pattern pattern = Pattern.compile(expression, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
            if (pattern.matcher("").find()) {
                throw new IllegalStateException("Policy pattern must not match empty input");
            }
            return pattern;
        }).toList();
    }

    private String revision(ObjectMapper mapper) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(mapper.writeValueAsBytes(policies));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException | JsonProcessingException exception) {
            throw new IllegalStateException("Unable to fingerprint policies", exception);
        }
    }

    public record CompiledPolicy(SafetyPolicy policy, List<Pattern> patterns, List<Pattern> contextPatterns) {
        public boolean matches(String text) {
            return patterns.stream().anyMatch(pattern -> pattern.matcher(text).find());
        }

        public boolean matchesContext(String text) {
            return contextPatterns.stream().anyMatch(pattern -> pattern.matcher(text).find());
        }
    }
}
