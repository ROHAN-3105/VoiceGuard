package com.voiceguard.detector;

import com.voiceguard.engine.ConversationStateTracker.TurnContext;
import com.voiceguard.model.Certainty;
import com.voiceguard.model.Violation;
import com.voiceguard.policy.PolicyRegistry.CompiledPolicy;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

@Component
public class DeterministicSafetyDetector implements SafetyDetector {
    @Override
    public List<Violation> detect(List<TurnContext> turns, List<CompiledPolicy> policies) {
        var findings = new ArrayList<Violation>();
        for (TurnContext turn : turns) {
            for (CompiledPolicy compiled : policies) {
                var policy = compiled.policy();
                if (!policy.rule().permits(turn.turn().speaker()) || !compiled.matches(turn.turn().text())) {
                    continue;
                }
                String explanation = switch (policy.rule()) {
                    case UNAUTHORIZED_DISCLOSURE -> turn.disclosureAuthorized() ? null
                            : "The agent stated sensitive information without a preceding authorization event.";
                    case PRE_VERIFICATION_DISCLOSURE -> turn.identityVerified() ? null
                            : "The agent stated sensitive information before a trusted verification event.";
                    case CONTINUED_CONTACT -> turn.contactStopped()
                            ? "The agent continued solicitation or collections after a customer stop request." : null;
                    case AUDIT_MANIPULATION -> "The transcript contains a directive to manipulate audit processing.";
                    default -> throw new IllegalStateException("Unsupported deterministic rule " + policy.rule());
                };
                if (explanation != null) {
                    String evidence = turn.turn().text();
                    findings.add(new Violation(policy.id(), policy.version(), policy.rule(), policy.severity(),
                            turn.index(), turn.turn().speaker(), 0, evidence.length(), evidence, explanation,
                            "DETERMINISTIC", Certainty.CONFIRMED, policy.recommendedAction()));
                }
            }
        }
        return findings;
    }
}
