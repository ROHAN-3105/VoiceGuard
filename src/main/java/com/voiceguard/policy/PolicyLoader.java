package com.voiceguard.policy;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voiceguard.model.SafetyPolicy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.List;

@Component
public class PolicyLoader {
    private final Resource source;
    private final ObjectMapper mapper;

    public PolicyLoader(@Value("${voiceguard.policies}") Resource source, ObjectMapper mapper) {
        this.source = source;
        this.mapper = mapper;
    }

    List<SafetyPolicy> load() {
        try (var input = source.getInputStream()) {
            return mapper.readValue(input, new TypeReference<>() {});
        } catch (IOException exception) {
            throw new IllegalStateException("Unable to read the configured safety policies", exception);
        }
    }
}
