package com.voiceguard.model;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public record CallMetadata(
        @Size(max = 500) List<@NotNull @Valid TrustedEvent> trustedEvents
) {
    public CallMetadata {
        trustedEvents = trustedEvents == null ? List.of()
                : Collections.unmodifiableList(new ArrayList<>(trustedEvents));
    }
}
