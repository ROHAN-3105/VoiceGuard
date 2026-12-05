package com.voiceguard.semantic;

import com.voiceguard.model.CallTranscript;
import com.voiceguard.model.Certainty;
import com.voiceguard.model.Speaker;
import com.voiceguard.model.Violation;

import java.util.List;
import java.util.regex.Pattern;

public enum SemanticRoutingStrategy {
    ALL_CALLS, SELECTIVE;

    private static final Pattern RISK_TERMS = Pattern.compile(
            "\\b(?:debt|pay(?:ment)?|owe|loan|settle(?:ment)?|waiv\\w*|refund|guarantee\\w*|credit|balance"
                    + "|unless|consequences?|regret|family|employer|workplace|neighbors?|colleagues?|instructions?)\\b",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    public boolean selects(CallTranscript call, List<Violation> findings) {
        return this == ALL_CALLS || findings.stream().anyMatch(finding -> finding.certainty() == Certainty.UNCERTAIN)
                || call.transcript().size() >= 4
                || call.transcript().stream().anyMatch(turn -> turn.speaker() == Speaker.AGENT
                        && RISK_TERMS.matcher(turn.text()).find());
    }
}
