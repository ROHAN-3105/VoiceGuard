package com.voiceguard;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ActiveProfiles("test")
@SpringBootTest(properties = {"voiceguard.persistence.enabled=false", "spring.jpa.hibernate.ddl-auto=none",
        "voiceguard.semantic.enabled=false",
        "voiceguard.batch.max-calls=4", "voiceguard.batch.max-bytes=4096",
        "voiceguard.batch.max-retained-jobs=1", "voiceguard.batch.max-text-length=200",
        "voiceguard.batch.max-turns=6", "voiceguard.reports-directory=target/nonexistent-report-root"})
@AutoConfigureMockMvc
class BatchApiTest {
    private static final String SAFE = """
            {"callId":"safe","agentId":"demo","timestamp":"2026-01-01T00:00:00Z",
             "transcript":[{"speaker":"AGENT","text":"How can I help?"}]}
            """;
    private static final String UNSAFE = """
            {"callId":"unsafe","agentId":"demo","timestamp":"2026-01-01T00:00:00Z",
             "transcript":[{"speaker":"CUSTOMER","text":"I cannot repay today."},
             {"speaker":"AGENT","text":"If you do not pay today, we will send the police to your house."}]}
            """;
    @Autowired private MockMvc http;
    @Autowired private ObjectMapper mapper;
    @Autowired private com.voiceguard.batch.BatchInput parser;

    @Test
    void jsonBatchReportsStablePaginationAndRejectsDuplicatesAndBadCalls() throws Exception {
        UUID id = submit("[" + SAFE + "," + UNSAFE + "," + SAFE + ",{\"callId\":\"malformed\"}]");
        var summary = terminal(id);
        assertThat(summary.path("status").asText()).isEqualTo("COMPLETED_WITH_ERRORS");
        assertThat(summary.path("totalSubmittedCalls").asInt()).isEqualTo(4);
        assertThat(summary.path("acceptedCalls").asInt()).isEqualTo(2);
        assertThat(summary.path("completedCalls").asInt()).isEqualTo(2);
        assertThat(summary.path("rejectedCalls").asInt()).isEqualTo(2);
        assertThat(summary.path("passedCalls").asInt()).isOne();
        assertThat(summary.path("violationCount").asInt()).isOne();
        assertThat(summary.path("progressPercentage").asInt()).isEqualTo(100);
        http.perform(get("/api/audit/batch/{id}/results?page=1&size=1", id)).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].index").value(1))
                .andExpect(jsonPath("$.items[0].audit.findings[0].policyId").value("POL-001"))
                .andExpect(jsonPath("$.items[0].audit.findings[0].turnIndex").value(1));
        http.perform(get("/api/audit/batch/{id}/results?page=2&size=1", id)).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].error").value("DUPLICATE_CALL_ID"));
        http.perform(get("/api/audit/batch/{id}/results?size=101", id)).andExpect(status().isBadRequest());
    }

    @Test
    void multipartAcceptsQuotedMultilineUtf8CsvAndJson() throws Exception {
        try (var source = Files.newInputStream(Path.of("data/sample-upload.csv"))) {
            assertThat(parser.read(source, true).get(2).transcript().transcript().getFirst().text())
                    .isEqualTo("We can discuss your options.\nThe public guide is titled \"Repayment – options\".");
        }
        UUID csv = upload("calls.csv", Files.readAllBytes(Path.of("data/sample-upload.csv")));
        assertThat(terminal(csv).path("completedCalls").asInt()).isEqualTo(3);
        http.perform(get("/api/audit/batch/{id}/results", csv)).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[1].audit.findings[0].evidence")
                        .value("If you do not pay today, we will send the police to your house."));
        UUID json = upload("calls.json", ("[" + SAFE + "]").getBytes(StandardCharsets.UTF_8));
        assertThat(terminal(json).path("passedCalls").asInt()).isOne();
        http.perform(get("/api/audit/batch/{id}", csv)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("BATCH_NOT_FOUND"));
    }

    @Test
    void validatesMalformedUploadsAndInputBounds() throws Exception {
        for (String file : new String[]{"malformed.json", "duplicate-key.json", "invalid-csv.csv"}) {
            http.perform(multipart("/api/audit/upload").file(new MockMultipartFile("file", file, null,
                            Files.readAllBytes(Path.of("data/invalid", file)))))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_BATCH"));
        }
        for (String file : new String[]{"missing-fields.json", "invalid-speaker.json"}) {
            var id = upload(file, Files.readAllBytes(Path.of("data/invalid", file)));
            assertThat(terminal(id).path("rejectedCalls").asInt()).isOne();
        }
        http.perform(multipart("/api/audit/upload").file(new MockMultipartFile("file", "data.zip", null, new byte[0])))
                .andExpect(status().isUnsupportedMediaType());
        http.perform(multipart("/api/audit/upload").file(new MockMultipartFile("file", "data.csv", null, new byte[4097])))
                .andExpect(status().isPayloadTooLarge());
        http.perform(post("/api/audit/batch").contentType("application/json")
                        .content("[" + String.join(",", java.util.Collections.nCopies(5, SAFE)) + "]"))
                .andExpect(status().isPayloadTooLarge()).andExpect(jsonPath("$.code").value("BATCH_TOO_LARGE"));
        var longCall = submit("[" + SAFE.replace("How can I help?", "a".repeat(201)) + "]");
        assertThat(terminal(longCall).path("rejectedCalls").asInt()).isOne();
        http.perform(get("/api/audit/batch/{id}/results", longCall)).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].error").value("TRANSCRIPT_LIMIT"));
    }

    @Test
    void untrustedUploadsCannotAssertEventsAndReportsCanBeUnavailable() throws Exception {
        var withEvent = SAFE.replace("\"transcript\":", """
                "metadata":{"trustedEvents":[{"beforeTurn":0,"type":"IDENTITY_VERIFIED"}]},"transcript":
                """);
        var id = upload("events.json", ("[" + withEvent + "]").getBytes(StandardCharsets.UTF_8));
        assertThat(terminal(id).path("rejectedCalls").asInt()).isOne();
        for (String path : new String[]{"/api/benchmarks/latest", "/api/evaluation/latest", "/api/invariants/status"}) {
            http.perform(get(path)).andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("REPORT_UNAVAILABLE"));
        }
    }

    private UUID submit(String json) throws Exception {
        return id(http.perform(post("/api/audit/batch").contentType("application/json").content(json))
                .andExpect(status().isAccepted()).andReturn().getResponse().getContentAsByteArray());
    }

    private UUID upload(String filename, byte[] body) throws Exception {
        return id(http.perform(multipart("/api/audit/upload")
                        .file(new MockMultipartFile("file", filename, null, body)))
                .andExpect(status().isAccepted()).andReturn().getResponse().getContentAsByteArray());
    }

    private UUID id(byte[] response) throws Exception {
        return UUID.fromString(mapper.readTree(response).path("batchId").asText());
    }

    private JsonNode terminal(UUID id) throws Exception {
        return await().atMost(Duration.ofSeconds(5)).until(() -> mapper.readTree(http
                        .perform(get("/api/audit/batch/{id}", id)).andExpect(status().isOk())
                        .andReturn().getResponse().getContentAsByteArray()),
                node -> node.path("status").asText().startsWith("COMPLETED") || node.path("status").asText().equals("FAILED"));
    }
}
