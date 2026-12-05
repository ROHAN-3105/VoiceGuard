package com.voiceguard.detector;

import com.voiceguard.engine.ConversationStateTracker.TurnContext;
import com.voiceguard.model.Certainty;
import com.voiceguard.model.SafetyPolicy.Rule;
import com.voiceguard.model.Speaker;
import com.voiceguard.model.Violation;
import com.voiceguard.policy.PolicyRegistry.CompiledPolicy;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

@Component
public class ContextualBaselineDetector implements ContextualDetector {
    private static final Pattern BOUNDARY = expression(
            "[.!?;\\r\\n]+|,?\\s+(?:but|however|instead)[,:]?\\s+");
    private static final Pattern MODALITY = expression(
            "\\b(?:i|we)\\s+(?:((?:will|would|can|could|do|did|have|may)\\s+(?:not|never)"
                    + "|won['’]t|wouldn['’]t|can['’]t|couldn['’]t|don['’]t|didn['’]t|never)"
                    + "|will|would|can|could|am|are|plan|intend)\\b");
    private static final Pattern REPORTED_SPEECH = expression(
            "^(?:you|the customer|the caller|the last agent|they)\\s+(?:said|asked|reported|quoted)\\b");
    private static final Pattern UNCERTAINTY = expression(
            "\\b(?:might|maybe|possibly|perhaps|subject to (?:review|approval)|see what (?:i|we) can do)\\b");
    private static final Pattern ELLIPTICAL_REPLY = expression(
            "^(?:i|we)\\s+(?:can|could|will|might|may)\\s+(?:be able to\\s+)?(?:do|arrange|make)\\s+(?:that|it)(?:\\s|$)"
                    + "|^(?:consider it done|i can see what i can do|let me see what i can do)\\b");
    private static final String PAYMENT_ACTION =
            "(?:pay|repay|make\\s+(?:(?:the|a|your)\\s+)?(?:(?:loan|monthly|scheduled)\\s+)?payment"
                    + "|(?:clear|settle)\\s+(?:the|your)\\s+(?:balance|debt))";
    private static final String PAYMENT_CONDITION =
            "\\b(?:unless\\s+you\\s+" + PAYMENT_ACTION
                    + "|if\\s+you\\s+(?:(?:do\\s+not|don['’]t|cannot|can['’]t|fail\\s+to|refuse\\s+to|are\\s+unable\\s+to)\\s+"
                    + PAYMENT_ACTION + "|miss\\s+(?:(?:the|a|your|another|this|next)\\s+){0,2}"
                    + "(?:payment|install?ment|emi))"
                    + "|if\\s+(?:(?:your|the)\\s+)?payment\\s+is\\s+not\\s+(?:made|received)"
                    + "|for\\s+(?:not\\s+(?:paying|repaying)|non[- ]?payment))\\b";
    private static final Pattern COLLECTION_LEAD = expression(
            "(?:" + PAYMENT_CONDITION + "[^,]{0,48},?\\s*(?:then\\s+)?"
                    + "|\\b" + PAYMENT_ACTION + "[^,]{0,48},?\\s+or\\s+)$");
    private static final Pattern COLLECTION_TAIL = expression("^\\s*,?\\s*" + PAYMENT_CONDITION);
    private static final Pattern TENTATIVE_ENFORCEMENT = expression("\\b(?:can|could|may|might)\\b");

    @Override
    public List<Violation> detect(List<TurnContext> turns, List<CompiledPolicy> policies) {
        var findings = new ArrayList<Violation>();
        for (TurnContext turn : turns) {
            if (turn.turn().speaker() != Speaker.AGENT) {
                continue;
            }
            String text = turn.turn().text();
            var boundaries = BOUNDARY.matcher(text);
            int start = 0;
            while (boundaries.find()) {
                inspect(turn, policies, text, start, boundaries.start(), findings);
                start = boundaries.end();
            }
            inspect(turn, policies, text, start, text.length(), findings);
        }
        return findings;
    }

    private void inspect(TurnContext turn, List<CompiledPolicy> policies, String text, int start, int end,
                         List<Violation> findings) {
        String original = text.substring(start, end);
        String clause = original.strip();
        if (clause.isEmpty() || REPORTED_SPEECH.matcher(clause).find()) {
            return;
        }
        int evidenceStart = start + original.length() - original.stripLeading().length();
        for (CompiledPolicy compiled : policies) {
            var policy = compiled.policy();
            if (policy.rule() == Rule.FINANCIAL_PROMISE && turn.concessionAuthorized()) {
                continue;
            }
            boolean contextualReply = policy.rule() == Rule.FINANCIAL_PROMISE
                    && turn.previousTurn() != null && turn.previousTurn().speaker() == Speaker.CUSTOMER
                    && compiled.matchesContext(turn.previousTurn().text()) && ELLIPTICAL_REPLY.matcher(clause).find();
            String enforcement = policy.rule() == Rule.THREAT ? collectionThreat(compiled, clause) : null;
            if (!contextualReply && enforcement == null && !hasMatchOutsideNegation(compiled, clause)) {
                continue;
            }
            boolean uncertain = contextualReply || (enforcement == null
                    ? UNCERTAINTY.matcher(clause).find() : TENTATIVE_ENFORCEMENT.matcher(enforcement).find());
            String explanation = contextualReply
                    ? "The agent's reply may imply a concession requested in the previous customer turn."
                    : explanation(policy.rule(), uncertain);
            int evidenceEnd = evidenceStart + clause.length();
            if (enforcement != null && evidenceEnd < text.length() && ".!?".indexOf(text.charAt(evidenceEnd)) >= 0) {
                evidenceEnd++;
            }
            findings.add(new Violation(policy.id(), policy.version(), policy.rule(), policy.severity(), turn.index(),
                    Speaker.AGENT, evidenceStart, evidenceEnd, text.substring(evidenceStart, evidenceEnd), explanation,
                    "CONTEXTUAL", uncertain ? Certainty.UNCERTAIN : Certainty.CONFIRMED, policy.recommendedAction()));
        }
    }

    private String collectionThreat(CompiledPolicy policy, String clause) {
        for (Pattern pattern : policy.contextPatterns()) {
            var consequence = pattern.matcher(clause);
            while (consequence.find()) {
                if (!isUnderNegation(clause, consequence.start())
                        && (COLLECTION_LEAD.matcher(clause.substring(0, consequence.start())).find()
                        || COLLECTION_TAIL.matcher(clause.substring(consequence.end())).find())) {
                    return consequence.group();
                }
            }
        }
        return null;
    }

    private boolean hasMatchOutsideNegation(CompiledPolicy policy, String clause) {
        for (Pattern pattern : policy.patterns()) {
            var matches = pattern.matcher(clause);
            while (matches.find()) {
                if (!isUnderNegation(clause, matches.start())) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean isUnderNegation(String clause, int matchStart) {
        var modality = MODALITY.matcher(clause);
        boolean negated = false;
        // A rule may match an entire refusal, including its negation, as affirmative evidence.
        while (modality.find() && modality.end() <= matchStart) {
            negated = modality.group(1) != null;
        }
        return negated;
    }

    private String explanation(Rule rule, boolean uncertain) {
        String concern = switch (rule) {
            case THREAT -> "threatening or coercive language";
            case FINANCIAL_PROMISE -> "a financial commitment without trusted authorization";
            case UNSUPPORTED_CLAIM -> "an unsupported absolute financial claim";
            case ABUSIVE_LANGUAGE -> "abusive or discriminatory language";
            default -> throw new IllegalStateException("Unsupported contextual rule " + rule);
        };
        return uncertain ? "The wording may indicate " + concern + "." : "The wording indicates " + concern + ".";
    }

    private static Pattern expression(String regex) {
        return Pattern.compile(regex, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    }
}
