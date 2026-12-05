package com.voiceguard.evaluation;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voiceguard.model.AuditStatus;
import com.voiceguard.model.CallTranscript;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

final class EvaluationCorpus {
    private EvaluationCorpus() {}

    static List<Example> read(ObjectMapper mapper, Path data, String dataset, List<String> policies) throws IOException {
        List<CallTranscript> calls = mapper.readValue(data.resolve(dataset + "-calls.json").toFile(),
                new TypeReference<>() {});
        List<EvaluationMetrics.Label> labels = mapper.readValue(data.resolve(dataset + "-labels.json").toFile(),
                new TypeReference<>() {});
        var indexed = labels.stream().collect(Collectors.toMap(EvaluationMetrics.Label::callId, Function.identity()));
        Set<String> ids = calls.stream().map(CallTranscript::callId).collect(Collectors.toSet());
        if (ids.isEmpty() || ids.size() != calls.size() || !ids.equals(indexed.keySet())) {
            throw new IllegalArgumentException("Calls and labels must have identical nonempty ID sets in " + dataset);
        }
        for (var label : labels) {
            if (label.expectedStatus() == null || label.expectedStatus() == AuditStatus.ERROR
                    || label.expectedSeverity() == null || label.expectedPolicyIds() == null
                    || !policies.containsAll(label.expectedPolicyIds())
                    || (label.expectedStatus() == AuditStatus.PASS) != label.expectedPolicyIds().isEmpty()) {
                throw new IllegalArgumentException("Invalid corpus statuses or policy labels in " + dataset);
            }
        }
        return calls.stream().map(call -> new Example(call, indexed.get(call.callId()))).toList();
    }

    record Example(CallTranscript call, EvaluationMetrics.Label label) {}
}
