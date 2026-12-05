package com.voiceguard.model;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public record CallTranscript(
        @NotBlank @Size(max = 128) String callId,
        @NotBlank @Size(max = 128) String agentId,
        @NotNull Instant timestamp,
        @Valid CallMetadata metadata,
        @NotEmpty @Size(max = 500) List<@NotNull @Valid ConversationTurn> transcript
) {
    public CallTranscript {
        // Keep null entries visible to Bean Validation while detaching from caller-owned lists.
        if (transcript != null) {
            transcript = Collections.unmodifiableList(new ArrayList<>(transcript));
        }
    }
}
