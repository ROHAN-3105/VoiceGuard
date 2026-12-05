package com.voiceguard.detector;

import com.voiceguard.engine.ConversationStateTracker.TurnContext;
import com.voiceguard.model.Violation;
import com.voiceguard.policy.PolicyRegistry.CompiledPolicy;

import java.util.List;

public interface SafetyDetector {
    List<Violation> detect(List<TurnContext> turns, List<CompiledPolicy> policies);
}
