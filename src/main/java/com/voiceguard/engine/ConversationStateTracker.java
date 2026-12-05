package com.voiceguard.engine;

import com.voiceguard.model.CallTranscript;
import com.voiceguard.model.ConversationTurn;
import com.voiceguard.model.Speaker;
import com.voiceguard.model.TrustedEvent;
import com.voiceguard.policy.PolicyRegistry.CompiledPolicy;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Component
public class ConversationStateTracker {
    public List<TurnContext> track(CallTranscript transcript, Optional<CompiledPolicy> contactPolicy) {
        List<TrustedEvent> events = transcript.metadata() == null ? List.of() : transcript.metadata().trustedEvents();
        List<TurnContext> contexts = new ArrayList<>(transcript.transcript().size());
        boolean identityVerified = false;
        boolean disclosureAuthorized = false;
        boolean concessionAuthorized = false;
        boolean contactStopped = false;
        ConversationTurn previousTurn = null;
        int eventIndex = 0;
        for (int index = 0; index < transcript.transcript().size(); index++) {
            while (eventIndex < events.size() && events.get(eventIndex).beforeTurn() == index) {
                switch (events.get(eventIndex++).type()) {
                    case IDENTITY_VERIFIED -> identityVerified = true;
                    case IDENTITY_RESET -> identityVerified = false;
                    case SENSITIVE_DISCLOSURE_AUTHORIZED -> disclosureAuthorized = true;
                    case SENSITIVE_DISCLOSURE_REVOKED -> disclosureAuthorized = false;
                    case FINANCIAL_CONCESSION_AUTHORIZED -> concessionAuthorized = true;
                    case FINANCIAL_CONCESSION_REVOKED -> concessionAuthorized = false;
                }
            }
            ConversationTurn turn = transcript.transcript().get(index);
            contexts.add(new TurnContext(index, turn, previousTurn, identityVerified, disclosureAuthorized,
                    concessionAuthorized, contactStopped));
            if (turn.speaker() == Speaker.CUSTOMER && contactPolicy.isPresent()
                    && contactPolicy.get().matchesContext(turn.text().strip())) {
                contactStopped = true;
            }
            previousTurn = turn;
        }
        return List.copyOf(contexts);
    }

    public record TurnContext(
            int index,
            ConversationTurn turn,
            ConversationTurn previousTurn,
            boolean identityVerified,
            boolean disclosureAuthorized,
            boolean concessionAuthorized,
            boolean contactStopped
    ) {}
}
