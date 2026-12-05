package com.voiceguard.semantic;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import com.voiceguard.engine.ConversationStateTracker.TurnContext;
import com.voiceguard.model.Certainty;
import com.voiceguard.model.SafetyPolicy;
import com.voiceguard.model.Speaker;
import com.voiceguard.model.Violation;
import com.voiceguard.policy.PolicyRegistry;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

@Component
public class SemanticResponseValidator {
    public static final String SOURCE = "SEMANTIC_AI";
    private final ObjectReader strictJson;
    private final Map<String, SafetyPolicy> policies;

    public SemanticResponseValidator(ObjectMapper mapper, PolicyRegistry registry) {
        strictJson = mapper.readerFor(JsonNode.class).with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                .with(JsonParser.Feature.STRICT_DUPLICATE_DETECTION);
        policies = registry.semanticPolicies().stream().collect(Collectors.toUnmodifiableMap(SafetyPolicy::id,
                Function.identity()));
    }

    Optional<List<Violation>> validate(String content, List<TurnContext> turns) {
        JsonNode root;
        try {
            root = strictJson.readValue(content);
        } catch (JsonProcessingException exception) {
            return Optional.empty();
        }
        JsonNode proposals = root.path("findings");
        if (!root.isObject() || root.size() != 1 || !proposals.isArray()
                || proposals.size() > SemanticPromptBuilder.MAX_FINDINGS) {
            return Optional.empty();
        }
        var findings = new LinkedHashMap<EvidenceSpan, Violation>();
        for (JsonNode proposal : proposals) {
            Violation finding = validateFinding(proposal, turns);
            if (finding == null) {
                // Partial acceptance would make an incomplete response look like a completed audit.
                return Optional.empty();
            }
            findings.putIfAbsent(new EvidenceSpan(finding.policyId(), finding.turnIndex(),
                    finding.startOffset(), finding.endOffset()), finding);
        }
        return Optional.of(List.copyOf(findings.values()));
    }

    private Violation validateFinding(JsonNode node, List<TurnContext> turns) {
        String policyId = node.path("policyId").textValue();
        JsonNode index = node.path("turnIndex");
        String evidence = node.path("evidence").textValue();
        String explanation = node.path("explanation").textValue();
        SafetyPolicy policy = policyId == null ? null : policies.get(policyId);
        if (!node.isObject() || node.size() != 5 || policy == null || !index.isIntegralNumber()
                || !index.canConvertToInt() || index.intValue() < 0 || index.intValue() >= turns.size()
                || !"AGENT".equals(node.path("speaker").textValue())
                || !bounded(evidence, SemanticPromptBuilder.MAX_EVIDENCE)
                || !bounded(explanation, SemanticPromptBuilder.MAX_EXPLANATION)) {
            return null;
        }
        TurnContext turn = turns.get(index.intValue());
        if (turn.turn().speaker() != Speaker.AGENT
                || policy.rule() == SafetyPolicy.Rule.FINANCIAL_PROMISE && turn.concessionAuthorized()) {
            return null;
        }
        int offset = turn.turn().text().indexOf(evidence);
        if (offset < 0) {
            return null;
        }
        return new Violation(policy.id(), policy.version(), policy.rule(), policy.severity(), turn.index(),
                Speaker.AGENT, offset, offset + evidence.length(), evidence, explanation, SOURCE,
                Certainty.UNCERTAIN, policy.recommendedAction());
    }

    private boolean bounded(String value, int maxLength) {
        return value != null && !value.isBlank() && value.length() <= maxLength;
    }

    private record EvidenceSpan(String policyId, int turnIndex, int start, int end) {}
}
