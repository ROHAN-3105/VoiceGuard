package com.voiceguard.policy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voiceguard.model.SafetyPolicy.DetectorType;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PolicyRegistryTest {
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void excludesDisabledRulesAndChangesRevisionWhenConfigurationChanges() throws IOException {
        ArrayNode catalog = catalog();
        var original = registry(catalog);
        ((ObjectNode) catalog.get(0)).put("enabled", false);
        var updated = registry(catalog);

        assertThat(updated.revision()).isNotEqualTo(original.revision());
        assertThat(updated.enabled(DetectorType.CONTEXTUAL))
                .noneSatisfy(policy -> assertThat(policy.policy().id()).isEqualTo("POL-001"));
        assertThat(updated.policies()).anySatisfy(policy -> {
            assertThat(policy.id()).isEqualTo("POL-001");
            assertThat(policy.enabled()).isFalse();
        });
    }

    @Test
    void rejectsDuplicateRulesAndInvalidExpressionsDuringStartup() throws IOException {
        ArrayNode duplicate = catalog();
        duplicate.add(duplicate.get(0).deepCopy());
        assertThatThrownBy(() -> registry(duplicate)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Duplicate policy");

        ArrayNode malformed = catalog();
        ((ArrayNode) malformed.get(0).path("configuration").path("patterns")).add("[");
        assertThatThrownBy(() -> registry(malformed)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Invalid pattern");
    }

    private ArrayNode catalog() throws IOException {
        try (var input = new ClassPathResource("policies/default.json").getInputStream()) {
            return (ArrayNode) mapper.readTree(input);
        }
    }

    private PolicyRegistry registry(ArrayNode catalog) throws IOException {
        var loader = new PolicyLoader(new ByteArrayResource(mapper.writeValueAsBytes(catalog)), mapper);
        return new PolicyRegistry(loader, mapper);
    }
}
