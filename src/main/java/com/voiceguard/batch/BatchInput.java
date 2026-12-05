package com.voiceguard.batch;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voiceguard.model.CallTranscript;
import com.voiceguard.model.ConversationTurn;
import com.voiceguard.model.Speaker;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.DuplicateHeaderMode;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.TreeMap;

@Component
public class BatchInput {
    private static final List<String> HEADERS = List.of("callId", "agentId", "timestamp", "turnIndex", "speaker", "text");
    private final ObjectMapper mapper;
    private final BatchLimits limits;

    public BatchInput(ObjectMapper mapper, BatchLimits limits) {
        this.mapper = mapper;
        this.limits = limits;
    }

    public List<Entry> read(InputStream source, boolean csv) {
        try {
            byte[] bytes = source.readNBytes(limits.maxBytes() + 1);
            if (bytes.length > limits.maxBytes()) {
                throw new BatchException(HttpStatus.PAYLOAD_TOO_LARGE, "UPLOAD_TOO_LARGE", "Input exceeds the byte limit.");
            }
            String text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
            if (text.startsWith("\uFEFF")) {
                text = text.substring(1);
            }
            List<Entry> entries = csv ? csv(text) : json(text);
            if (entries.isEmpty()) {
                throw invalid("Submit at least one transcript.");
            }
            return entries;
        } catch (IOException | UncheckedIOException exception) {
            throw invalid(csv ? "File must contain well-formed UTF-8 CSV." : "Input must contain well-formed UTF-8 JSON.");
        }
    }

    private List<Entry> json(String text) throws JsonProcessingException {
        JsonNode root = mapper.readTree(text);
        if (root == null || !root.isArray()) {
            throw invalid("Provide a JSON array of call transcripts.");
        }
        checkCount(root.size());
        List<Entry> entries = new ArrayList<>(root.size());
        for (JsonNode node : root) {
            String id = node.path("callId").isTextual() && node.path("callId").textValue().length() <= 128
                    ? node.path("callId").textValue() : null;
            try {
                entries.add(new Entry(id, mapper.treeToValue(node, CallTranscript.class), null));
            } catch (JsonProcessingException exception) {
                entries.add(new Entry(id, null, "INVALID_TRANSCRIPT"));
            }
        }
        return entries;
    }

    private List<Entry> csv(String text) throws IOException {
        var format = CSVFormat.RFC4180.builder().setHeader().setSkipHeaderRecord(true)
                .setDuplicateHeaderMode(DuplicateHeaderMode.DISALLOW).get();
        var calls = new LinkedHashMap<String, CsvCall>();
        try (var parser = format.parse(new StringReader(text))) {
            if (!parser.getHeaderNames().equals(HEADERS)) {
                throw invalid("CSV headers must be callId,agentId,timestamp,turnIndex,speaker,text in that order.");
            }
            for (var row : parser) {
                if (!row.isConsistent()) {
                    throw invalid("Each CSV row must have six fields.");
                }
                String id = row.get("callId");
                if (id.isBlank() || id.length() > 128) {
                    throw invalid("Every CSV row requires a callId of at most 128 characters.");
                }
                var call = calls.computeIfAbsent(id, key -> new CsvCall(row.get("agentId"), row.get("timestamp")));
                checkCount(calls.size());
                if (call.error != null) {
                    continue;
                }
                try {
                    int index = Integer.parseInt(row.get("turnIndex"));
                    if (index < 0 || index >= limits.maxTurns() || !call.agent.equals(row.get("agentId"))
                            || !call.timestamp.equals(row.get("timestamp"))) {
                        call.error = "INVALID_CSV_CALL";
                    } else if (call.turns.putIfAbsent(index,
                            new ConversationTurn(Speaker.valueOf(row.get("speaker")), row.get("text"))) != null) {
                        call.error = "DUPLICATE_TURN_INDEX";
                    }
                } catch (IllegalArgumentException exception) {
                    call.error = "INVALID_CSV_CALL";
                }
            }
        } catch (IllegalArgumentException exception) {
            throw invalid("Malformed or duplicate CSV headers.");
        }
        return calls.entrySet().stream().map(entry -> entry.getValue().entry(entry.getKey())).toList();
    }

    private void checkCount(int count) {
        if (count > limits.maxCalls()) {
            throw new BatchException(HttpStatus.PAYLOAD_TOO_LARGE, "BATCH_TOO_LARGE", "Too many calls in this batch.");
        }
    }

    private BatchException invalid(String message) {
        return new BatchException(HttpStatus.BAD_REQUEST, "INVALID_BATCH", message);
    }

    public record Entry(String callId, CallTranscript transcript, String error) {}

    private static final class CsvCall {
        private final String agent;
        private final String timestamp;
        private final TreeMap<Integer, ConversationTurn> turns = new TreeMap<>();
        private String error;

        private CsvCall(String agent, String timestamp) {
            this.agent = agent;
            this.timestamp = timestamp;
        }

        private Entry entry(String id) {
            if (error != null || turns.isEmpty() || turns.lastKey() != turns.size() - 1) {
                return new Entry(id, null, error == null ? "INVALID_CSV_CALL" : error);
            }
            try {
                return new Entry(id, new CallTranscript(id, agent, Instant.parse(timestamp), null,
                        List.copyOf(turns.values())), null);
            } catch (DateTimeParseException exception) {
                return new Entry(id, null, "INVALID_CSV_CALL");
            }
        }
    }
}
