package com.voiceguard.model;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record ConversationTurn(
        @NotNull Speaker speaker,
        @NotBlank @Size(max = 4000) String text
) {}
