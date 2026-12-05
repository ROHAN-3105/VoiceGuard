package com.voiceguard.persistence;

import com.voiceguard.model.CallMetadata;
import com.voiceguard.model.CallTranscript;
import com.voiceguard.model.ConversationTurn;
import com.voiceguard.model.Speaker;
import jakarta.persistence.*;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "calls")
class StoredCall {
    @Id @Column(name = "call_key")
    String key;
    String callId;
    String agentId;
    String contentHash;
    long conversationEpoch;
    int conversationNano;
    @Column(columnDefinition = "text")
    String trustedEvents;
    Instant createdAt;

    @ElementCollection
    @CollectionTable(name = "conversation_turns", joinColumns = @JoinColumn(name = "call_key"))
    @OrderColumn(name = "turn_index")
    private List<Turn> turns = new ArrayList<>();

    protected StoredCall() {}

    StoredCall(String key, String contentHash, CallTranscript transcript, String trustedEvents, Instant now) {
        this.key = key;
        this.contentHash = contentHash;
        callId = transcript.callId();
        agentId = transcript.agentId();
        conversationEpoch = transcript.timestamp().getEpochSecond();
        conversationNano = transcript.timestamp().getNano();
        this.trustedEvents = trustedEvents;
        createdAt = now;
        transcript.transcript().forEach(turn -> turns.add(new Turn(turn)));
    }

    CallTranscript transcript(CallMetadata metadata) {
        return new CallTranscript(callId, agentId, Instant.ofEpochSecond(conversationEpoch, conversationNano), metadata,
                turns.stream().map(turn -> new ConversationTurn(turn.speaker, turn.utterance)).toList());
    }

    @Embeddable
    static class Turn {
        @Enumerated(EnumType.STRING)
        Speaker speaker;
        String utterance;

        protected Turn() {}

        Turn(ConversationTurn turn) {
            speaker = turn.speaker();
            utterance = turn.text();
        }
    }
}
