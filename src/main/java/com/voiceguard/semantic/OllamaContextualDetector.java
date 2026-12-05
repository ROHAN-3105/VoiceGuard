package com.voiceguard.semantic;

import com.voiceguard.engine.ConversationStateTracker.TurnContext;
import com.voiceguard.model.AuditResult.SemanticTiming;
import com.voiceguard.model.CallTranscript;
import com.voiceguard.model.SemanticStatus;
import com.voiceguard.model.Violation;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

import java.util.List;

@Lazy
@Component
public class OllamaContextualDetector {
    private final SemanticAnalysisProperties properties;
    private final OllamaClient client;
    private final SemanticPromptBuilder prompts;
    private final SemanticResponseValidator validator;

    public OllamaContextualDetector(SemanticAnalysisProperties properties, @Lazy OllamaClient client,
                                    SemanticPromptBuilder prompts, SemanticResponseValidator validator) {
        this.properties = properties;
        this.client = client;
        this.prompts = prompts;
        this.validator = validator;
    }

    public SemanticAnalysisResult analyze(CallTranscript call, List<TurnContext> turns, List<Violation> javaFindings) {
        if (!properties.enabled()) {
            return SemanticAnalysisResult.skipped(SemanticStatus.DISABLED);
        }
        if (!properties.routingStrategy().selects(call, javaFindings)) {
            return SemanticAnalysisResult.skipped(SemanticStatus.NOT_SELECTED);
        }
        var request = prompts.build(call, turns);
        if (request.isEmpty()) {
            return SemanticAnalysisResult.skipped(SemanticStatus.INPUT_LIMIT_EXCEEDED);
        }
        long started = System.nanoTime();
        int attempts = 0;
        OllamaClient.ChatOutcome response;
        do {
            response = client.chat(request.get());
            attempts++;
        } while (response.retryable() && attempts <= properties.retryLimit());
        var timing = new SemanticTiming(System.nanoTime() - started, response.loadNanos(), response.totalNanos(),
                attempts);
        if (response.status() != SemanticStatus.COMPLETED) {
            return new SemanticAnalysisResult(response.status(), List.of(), timing);
        }
        return validator.validate(response.content(), turns)
                .map(findings -> new SemanticAnalysisResult(SemanticStatus.COMPLETED, findings, timing))
                .orElseGet(() -> new SemanticAnalysisResult(SemanticStatus.INVALID_RESPONSE, List.of(), timing));
    }
}
