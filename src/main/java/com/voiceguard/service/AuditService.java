package com.voiceguard.service;

import com.voiceguard.detector.ContextualDetector;
import com.voiceguard.detector.DeterministicSafetyDetector;
import com.voiceguard.engine.ConversationStateTracker;
import com.voiceguard.engine.ConversationStateTracker.TurnContext;
import com.voiceguard.engine.DecisionEngine;
import com.voiceguard.exception.InvalidTranscriptException;
import com.voiceguard.exception.InvalidTranscriptException.Issue;
import com.voiceguard.invariant.InvariantVerifier;
import com.voiceguard.model.AuditResult;
import com.voiceguard.model.AuditMode;
import com.voiceguard.model.CallTranscript;
import com.voiceguard.model.SafetyPolicy;
import com.voiceguard.model.SemanticStatus;
import com.voiceguard.model.Speaker;
import com.voiceguard.model.TrustedEvent;
import com.voiceguard.model.Violation;
import com.voiceguard.policy.PolicyRegistry;
import com.voiceguard.policy.PolicyRegistry.CompiledPolicy;
import com.voiceguard.semantic.OllamaContextualDetector;
import com.voiceguard.semantic.SemanticAnalysisResult;
import jakarta.validation.Validator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;

@Service
public class AuditService {
    private static final Logger LOG = LoggerFactory.getLogger(AuditService.class);

    private final Validator validator;
    private final PolicyRegistry registry;
    private final ConversationStateTracker stateTracker;
    private final DeterministicSafetyDetector deterministic;
    private final ContextualDetector contextual;
    private final DecisionEngine decisionEngine;
    private final InvariantVerifier invariantVerifier;
    private final OllamaContextualDetector semantic;
    private final List<CompiledPolicy> deterministicPolicies;
    private final List<CompiledPolicy> contextualPolicies;
    private final Optional<CompiledPolicy> contactPolicy;

    public AuditService(Validator validator, PolicyRegistry registry, ConversationStateTracker stateTracker,
                        DeterministicSafetyDetector deterministic, ContextualDetector contextual,
                        DecisionEngine decisionEngine, InvariantVerifier invariantVerifier) {
        this(validator, registry, stateTracker, deterministic, contextual, decisionEngine, invariantVerifier, null);
    }

    @Autowired
    public AuditService(Validator validator, PolicyRegistry registry, ConversationStateTracker stateTracker,
                        DeterministicSafetyDetector deterministic, ContextualDetector contextual,
                        DecisionEngine decisionEngine, InvariantVerifier invariantVerifier,
                        @Lazy OllamaContextualDetector semantic) {
        this.validator = validator;
        this.registry = registry;
        this.stateTracker = stateTracker;
        this.deterministic = deterministic;
        this.contextual = contextual;
        this.decisionEngine = decisionEngine;
        this.invariantVerifier = invariantVerifier;
        this.semantic = semantic;
        deterministicPolicies = registry.enabled(SafetyPolicy.DetectorType.DETERMINISTIC);
        contextualPolicies = registry.enabled(SafetyPolicy.DetectorType.CONTEXTUAL);
        contactPolicy = deterministicPolicies.stream()
                .filter(policy -> policy.policy().rule() == SafetyPolicy.Rule.CONTINUED_CONTACT).findFirst();
    }

    public AuditResult audit(CallTranscript transcript, boolean acceptTrustedEvents) {
        return audit(transcript, acceptTrustedEvents, AuditMode.STANDARD);
    }

    public AuditResult audit(CallTranscript transcript, boolean acceptTrustedEvents, AuditMode mode) {
        validate(transcript, acceptTrustedEvents);
        try {
            var turns = stateTracker.track(transcript, contactPolicy);
            var findings = new ArrayList<>(deterministic.detect(turns, deterministicPolicies));
            findings.addAll(contextual.detect(turns, contextualPolicies));
            var analysis = mode == AuditMode.HYBRID && semantic != null
                    ? analyze(transcript, turns, findings) : SemanticAnalysisResult.skipped(SemanticStatus.DISABLED);
            findings.addAll(analysis.findings());
            AuditResult result = decisionEngine.decide(transcript, registry.revision(), findings, mode, analysis);
            invariantVerifier.verify(transcript, registry.revision(), registry.policies(), result);
            return result;
        } catch (RuntimeException exception) {
            // Detector exceptions can carry transcript text. Keep diagnostics free of input values.
            LOG.error("Audit pipeline failed ({})", exception.getClass().getSimpleName());
            return decisionEngine.failure(transcript, registry.revision(), mode);
        }
    }

    private SemanticAnalysisResult analyze(CallTranscript transcript, List<TurnContext> turns,
                                           List<Violation> findings) {
        try {
            return semantic.analyze(transcript, turns, findings);
        } catch (RuntimeException exception) {
            LOG.warn("Semantic analysis failed ({})", exception.getClass().getSimpleName());
            return SemanticAnalysisResult.skipped(SemanticStatus.PIPELINE_ERROR);
        }
    }

    public void validate(CallTranscript transcript, boolean acceptTrustedEvents) {
        if (transcript == null) {
            throw invalid("transcript", "A call transcript is required.");
        }
        var issues = validator.validate(transcript).stream()
                .map(violation -> new Issue(violation.getPropertyPath().toString(), violation.getMessage()))
                .sorted(Comparator.comparing(Issue::field).thenComparing(Issue::message)).toList();
        if (!issues.isEmpty()) {
            throw new InvalidTranscriptException(issues);
        }
        if (transcript.transcript().stream().noneMatch(turn -> turn.speaker() == Speaker.AGENT)) {
            throw invalid("transcript", "Include at least one AGENT turn.");
        }
        if (transcript.metadata() != null && !transcript.metadata().trustedEvents().isEmpty()) {
            if (!acceptTrustedEvents) {
                throw invalid("metadata.trustedEvents", "This endpoint does not accept trusted events.");
            }
            validateEvents(transcript.metadata().trustedEvents(), transcript.transcript().size());
        }
    }

    private void validateEvents(List<TrustedEvent> events, int turnCount) {
        int previous = -1;
        var scopes = EnumSet.noneOf(EventScope.class);
        for (TrustedEvent event : events) {
            int turn = event.beforeTurn();
            if (turn < previous || turn >= turnCount) {
                throw invalid("metadata.trustedEvents", "Events must be ordered and reference existing turns.");
            }
            if (turn != previous) {
                scopes.clear();
            }
            var scope = switch (event.type()) {
                case IDENTITY_VERIFIED, IDENTITY_RESET -> EventScope.IDENTITY;
                case SENSITIVE_DISCLOSURE_AUTHORIZED, SENSITIVE_DISCLOSURE_REVOKED -> EventScope.DISCLOSURE;
                case FINANCIAL_CONCESSION_AUTHORIZED, FINANCIAL_CONCESSION_REVOKED -> EventScope.CONCESSION;
            };
            if (!scopes.add(scope)) {
                throw invalid("metadata.trustedEvents", "Include at most one event per scope before each turn.");
            }
            previous = turn;
        }
    }

    private InvalidTranscriptException invalid(String field, String message) {
        return new InvalidTranscriptException(List.of(new Issue(field, message)));
    }

    private enum EventScope {
        IDENTITY, DISCLOSURE, CONCESSION
    }
}
