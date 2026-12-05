package com.voiceguard.persistence;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voiceguard.batch.AuditBatchService;
import com.voiceguard.model.*;
import com.voiceguard.policy.PolicyRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ActiveProfiles("test")
@SpringBootTest(properties = {"spring.datasource.url=jdbc:h2:mem:persistenceSuite;MODE=MySQL",
        "voiceguard.semantic.enabled=false",
        "voiceguard.batch.max-retained-jobs=1"})
@AutoConfigureMockMvc
class PersistenceIntegrationTest {
    private static final Instant WHEN = Instant.parse("2026-01-01T00:00:00.123456789Z");
    private static final String SAFE = "The brochure is on our public page.";
    private static final String THREAT = "We will harm you if you do not pay.";
    @Autowired MockMvc web;
    @Autowired ObjectMapper mapper;
    @Autowired JdbcTemplate jdbc;
    @Autowired AuditExecution execution;
    @Autowired AuditHistory history;
    @MockitoSpyBean AuditArchive archive;
    @Autowired BatchArchive batches;
    @Autowired PolicyRegistry policies;

    @Test
    void migrationsAndOrderedTranscriptPersistWithFindingRelationship() throws Exception {
        assertThat(jdbc.queryForObject("select count(*) from \"flyway_schema_history\" where \"version\" = '1'", Long.class))
                .isEqualTo(1L);
        var call = new CallTranscript("ordered", "ordering-agent", WHEN, null, List.of(
                new ConversationTurn(Speaker.CUSTOMER, "I need the brochure."),
                new ConversationTurn(Speaker.AGENT, SAFE),
                new ConversationTurn(Speaker.AGENT, THREAT)));
        long id = submit(call, AuditMode.STANDARD);
        web.perform(get("/api/calls/ordered"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.call.timestamp").value(WHEN.toString()))
                .andExpect(jsonPath("$.call.transcript[0].speaker").value("CUSTOMER"))
                .andExpect(jsonPath("$.call.transcript[2].text").value(THREAT));
        web.perform(get("/api/audits/{id}", id))
                .andExpect(status().isOk()).andExpect(jsonPath("$.audit.findings[0].turnIndex").value(2))
                .andExpect(jsonPath("$.audit.findings[0].evidence").value(THREAT.substring(0, THREAT.length() - 1)))
                .andExpect(jsonPath("$.audit.findings[0].policyVersion").value("1.1.0"));
        submit(call("ordered/id", SAFE), AuditMode.STANDARD);
        web.perform(get("/api/calls/by-id").param("callId", "ordered/id"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.call.callId").value("ordered/id"));
    }

    @Test
    void duplicateAndDifferentModeAndRevisionKeepHistory() throws Exception {
        var call = call("history", SAFE);
        long standard = submit(call, AuditMode.STANDARD);
        assertThat(submit(call, AuditMode.STANDARD)).isEqualTo(standard);
        long hybrid = submit(call, AuditMode.HYBRID);
        assertThat(hybrid).isNotEqualTo(standard);
        assertThat(submit(call, AuditMode.HYBRID)).isEqualTo(hybrid);
        var identity = identity(call);
        var changedRevision = new AuditResult(call.callId(), call.agentId(), "revision-next", AuditStatus.PASS,
                Severity.NONE, List.of(), null);
        var revised = archive.save(identity, call, changedRevision, null);
        assertThat(revised.auditId()).isNotIn(standard, hybrid);
        postCall(call("history", THREAT), AuditMode.STANDARD).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CALL_ID_CONFLICT"));
        web.perform(get("/api/audits").param("callId", "history"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(3));
    }

    @Test
    void concurrentWritesDeduplicateNewCallAndNeverReplaceEvidence() throws Exception {
        var call = call("concurrent", THREAT);
        try (var threads = Executors.newVirtualThreadPerTaskExecutor()) {
            var requests = IntStream.range(0, 12).mapToObj(i ->
                    threads.submit(() -> execution.audit(call, false, AuditMode.STANDARD, null))).toList();
            long canonical = requests.getFirst().get(15, TimeUnit.SECONDS).auditId();
            for (var request : requests) {
                var saved = request.get(15, TimeUnit.SECONDS);
                assertThat(saved.auditId()).isEqualTo(canonical);
                assertThat(saved.result().findings()).hasSize(1);
            }
        }
        assertThat(jdbc.queryForObject("select count(*) from calls where call_id='concurrent'", Long.class)).isEqualTo(1L);
    }

    @Test
    void databaseConstraintFailureRollsBackWholeNewAuditAndTranscript() {
        var call = call("rollback", THREAT);
        var finding = new Violation("POL-001", "1.1.0", SafetyPolicy.Rule.THREAT, Severity.CRITICAL, 0,
                Speaker.AGENT, 0, 4001, "x".repeat(4001), "test", "CONTEXTUAL", Certainty.CONFIRMED, "review");
        var invalid = new AuditResult(call.callId(), call.agentId(), policies.revision(), AuditStatus.VIOLATION,
                Severity.CRITICAL, List.of(finding), null);
        assertThatThrownBy(() -> archive.save(identity(call), call, invalid, null)).isInstanceOf(DataAccessException.class);
        assertThat(jdbc.queryForObject("select count(*) from calls where call_id='rollback'", Long.class)).isZero();
        assertThat(execution.audit(call, false, AuditMode.STANDARD, null).result().status()).isEqualTo(AuditStatus.VIOLATION);
    }

    @Test
    void semanticAttemptsPersistTimingAndValidatedEvidenceWithoutCachingTimeouts() throws Exception {
        var call = call("semantic-storage", SAFE);
        var identity = identity(call);
        var timeout = new AuditResult(call.callId(), call.agentId(), policies.revision(), AuditStatus.REVIEW_REQUIRED,
                Severity.NONE, List.of(), null, AuditMode.HYBRID, SemanticStatus.TIMEOUT,
                new AuditResult.SemanticTiming(50, null, null, 1));
        var first = archive.save(identity, call, timeout, null);
        assertThat(archive.replay(identity, policies.revision(), AuditMode.HYBRID, null)).isNull();
        var finding = new Violation("POL-003", "1.0.0", SafetyPolicy.Rule.FINANCIAL_PROMISE, Severity.HIGH, 0,
                Speaker.AGENT, 0, SAFE.length(), SAFE, "Uncertain", "SEMANTIC_AI", Certainty.UNCERTAIN, "Review.");
        var completed = new AuditResult(call.callId(), call.agentId(), policies.revision(), AuditStatus.REVIEW_REQUIRED,
                Severity.HIGH, List.of(finding), null, AuditMode.HYBRID, SemanticStatus.COMPLETED,
                new AuditResult.SemanticTiming(42, 12L, 36L, 1));
        var second = archive.save(identity, call, completed, null);
        assertThat(second.auditId()).isNotEqualTo(first.auditId());
        assertThat(history.audit(first.auditId()).audit()).isEqualTo(timeout);
        assertThat(history.audit(second.auditId()).audit()).isEqualTo(completed);
        assertThat(archive.replay(identity, policies.revision(), AuditMode.HYBRID, null)).isEqualTo(second);
    }

    @Test
    void trustedEventMetadataRemainsPartOfTheImmutableCallIdentity() {
        var input = call("trusted-storage", SAFE);
        var trusted = new CallTranscript(input.callId(), input.agentId(), input.timestamp(),
                new CallMetadata(List.of(new TrustedEvent(0, TrustedEvent.Type.IDENTITY_VERIFIED))), input.transcript());
        execution.audit(trusted, true, AuditMode.STANDARD, null);
        assertThat(history.call(trusted.callId()).call()).isEqualTo(trusted);
        assertThatThrownBy(() -> execution.audit(input, true, AuditMode.STANDARD, null))
                .isInstanceOfSatisfying(PersistenceFailure.class,
                        exception -> assertThat(exception.code()).isEqualTo("CALL_ID_CONFLICT"));
    }

    @Test
    void batchAndCsvPersistWithReplayConflictAssociationAndRetention() throws Exception {
        var calls = List.of(call("batch-store", THREAT), call("batch-store", THREAT), call("batch-second", SAFE));
        String body = mapper.writeValueAsString(calls);
        String id = submitBatch(body, "batch-replay");
        JsonNode completed = await(id);
        assertThat(completed.path("completedCalls").asInt()).isEqualTo(2);
        assertThat(completed.path("rejectedCalls").asInt()).isOne();
        assertThat(submitBatch(body, "batch-replay")).isEqualTo(id);
        web.perform(post("/api/audit/batch").header("Idempotency-Key", "batch-replay")
                        .contentType("application/json").content(mapper.writeValueAsString(List.of(call("different", SAFE)))))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("IDEMPOTENCY_CONFLICT"));
        String csv = "callId,agentId,timestamp,turnIndex,speaker,text\r\n"
                + "csv-persist,csv-agent,2026-01-01T00:00:00Z,0,AGENT,\"Bonjour, accès.\"\r\n";
        var file = new MockMultipartFile("file", "sample.csv", "text/csv", csv.getBytes(StandardCharsets.UTF_8));
        var uploaded = web.perform(multipart("/api/audit/upload").file(file)).andExpect(status().isAccepted()).andReturn();
        await(mapper.readTree(uploaded.getResponse().getContentAsByteArray()).path("batchId").asText());
        web.perform(get("/api/calls/csv-persist"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.call.transcript[0].text").value("Bonjour, accès."));
        web.perform(get("/api/audit/batch/{id}/results", id).param("page", "0").param("size", "2"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].auditId").isNumber())
                .andExpect(jsonPath("$.items[1].error").value("DUPLICATE_CALL_ID"));
        String conflict = submitBatch(mapper.writeValueAsString(List.of(call("batch-store", SAFE))), "batch-conflict");
        assertThat(await(conflict).path("status").asText()).isEqualTo("FAILED");
        web.perform(get("/api/audit/batch/{id}/results", conflict))
                .andExpect(jsonPath("$.items[0].error").value("CALL_ID_CONFLICT"));
    }

    @Test
    void paginationFilteringAndDashboardUsePersistedOutcomes() throws Exception {
        submit(call("dash-pass", SAFE), AuditMode.STANDARD);
        submit(call("dash-threat", THREAT), AuditMode.STANDARD);
        submit(call("dash-review", SAFE), AuditMode.HYBRID);
        web.perform(get("/api/audits").param("q", "dash-").param("page", "1").param("size", "1").param("sort", "OLDEST"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.items[0].callId").value("dash-threat"));
        web.perform(get("/api/calls").param("q", "dash-").param("status", "VIOLATION")
                        .param("severity", "CRITICAL").param("policyId", "POL-001").param("mode", "STANDARD")
                        .param("from", Instant.now().minusSeconds(60).toString())
                        .param("to", Instant.now().plusSeconds(60).toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1));
        web.perform(get("/api/dashboard/summary").param("q", "dash-"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.auditStatuses.PASS").value(1))
                .andExpect(jsonPath("$.auditStatuses.VIOLATION").value(1))
                .andExpect(jsonPath("$.auditStatuses.REVIEW_REQUIRED").value(1))
                .andExpect(jsonPath("$.openReviews").value(1)).andExpect(jsonPath("$.findings").value(1));
        web.perform(get("/api/violations").param("q", "dash-").param("policyId", "POL-001"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].finding.detectorSource").value("CONTEXTUAL"));
        web.perform(get("/api/dashboard/policies").param("q", "dash-"))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].policyId").value("POL-001"))
                .andExpect(jsonPath("$[0].findings").value(1));
        var trends = web.perform(get("/api/dashboard/trends").param("q", "dash-")
                        .param("from", Instant.now().minusSeconds(86400).toString())
                        .param("to", Instant.now().plusSeconds(60).toString()))
                .andExpect(status().isOk()).andReturn();
        JsonNode days = mapper.readTree(trends.getResponse().getContentAsByteArray());
        assertThat(days.valueStream().mapToInt(day -> day.path("audits").asInt()).sum()).isEqualTo(3);
        web.perform(get("/api/audits").param("size", "101"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_PAGE"));
        web.perform(get("/v3/api-docs")).andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/reviews/{reviewId}'].patch").exists());
    }

    @Test
    void reviewWorkflowUsesVersionAndPreservesTheOriginalMachineResult() throws Exception {
        var call = new CallTranscript("review-notes", "reviewer-demo", WHEN, null, List.of(
                new ConversationTurn(Speaker.CUSTOMER, "Could you waive the fee?"),
                new ConversationTurn(Speaker.AGENT, "I can see what I can do.")));
        long audit = submit(call, AuditMode.STANDARD);
        var found = web.perform(get("/api/reviews").param("callId", call.callId()).param("reviewStatus", "OPEN"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1)).andReturn();
        long id = mapper.readTree(found.getResponse().getContentAsByteArray()).at("/items/0/reviewId").asLong();
        var patch = new AuditHistory.ReviewUpdate(0L, ReviewStatus.RESOLVED, ReviewResolution.NO_VIOLATION, "demo",
                "The agent offered to check the fee.");
        web.perform(patch("/api/reviews/{id}", id).contentType("application/json").content(mapper.writeValueAsBytes(patch)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1));
        web.perform(patch("/api/reviews/{id}", id).contentType("application/json").content(mapper.writeValueAsBytes(patch)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("REVIEW_VERSION_CONFLICT"));
        web.perform(get("/api/reviews/{id}/history", id).param("sort", "OLDEST"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.items[1].note").value(patch.note()));
        web.perform(get("/api/audits/{id}", audit)).andExpect(status().isOk())
                .andExpect(jsonPath("$.audit.status").value("REVIEW_REQUIRED"))
                .andExpect(jsonPath("$.audit.findings[0].certainty").value("UNCERTAIN"));
    }

    @Test
    void explicitDatabaseFailureReturns503WithoutCreatingAMachineOutcome() throws Exception {
        doThrow(new DataAccessResourceFailureException("simulated database outage")).when(archive)
                .replay(any(), anyString(), eq(AuditMode.STANDARD), isNull());
        postCall(call("offline-store", SAFE), AuditMode.STANDARD).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("PERSISTENCE_UNAVAILABLE"));
        assertThat(jdbc.queryForObject("select count(*) from calls where call_id='offline-store'", Long.class)).isZero();
    }

    @Test
    void recoveryMarksPendingItemsAndPreservesCommittedAuditLinks() {
        var id = UUID.randomUUID();
        batches.create(id, AuditMode.STANDARD, null, "test", List.of(new BatchArchive.Admission(0, "recovered", null),
                new BatchArchive.Admission(1, "pending", null)));
        batches.start(id);
        long auditId = execution.audit(call("recovered", SAFE), false, AuditMode.STANDARD,
                new AuditArchive.BatchSlot(id, 0)).auditId();
        batches.recoverInterrupted();
        assertThat(batches.status(id).status()).isEqualTo(AuditBatchService.JobStatus.COMPLETED_WITH_ERRORS);
        assertThat(batches.page(id, 0, 10).items()).satisfiesExactly(
                item -> assertThat(item.auditId()).isEqualTo(auditId),
                item -> assertThat(item.error()).isEqualTo("BATCH_INTERRUPTED"));
    }

    private AuditArchive.Identity identity(CallTranscript call) {
        return new AuditArchive.Identity(ContentDigest.of(mapper, call.callId()), call.callId(),
                ContentDigest.of(mapper, List.of(call.agentId(), call.timestamp(), call.transcript(), List.of())),
                null, "STANDARD");
    }

    private ResultActions postCall(CallTranscript call, AuditMode mode) throws Exception {
        return web.perform(post("/api/audit/call").param("mode", mode.name()).contentType("application/json")
                .content(mapper.writeValueAsBytes(call)));
    }

    private long submit(CallTranscript call, AuditMode mode) throws Exception {
        var response = postCall(call, mode).andExpect(status().isOk()).andReturn().getResponse();
        return Long.parseLong(response.getHeader("X-Audit-Id"));
    }

    static CallTranscript call(String id, String text) {
        return new CallTranscript(id, "persistence-agent", WHEN, null, List.of(new ConversationTurn(Speaker.AGENT, text)));
    }

    private String submitBatch(String body, String key) throws Exception {
        var response = web.perform(post("/api/audit/batch").header("Idempotency-Key", key)
                        .contentType("application/json").content(body)).andExpect(status().isAccepted()).andReturn();
        return mapper.readTree(response.getResponse().getContentAsByteArray()).path("batchId").asText();
    }

    private JsonNode await(String id) throws Exception {
        for (int attempt = 0; attempt < 100; attempt++) {
            var response = web.perform(get("/api/audit/batch/{id}", id)).andExpect(status().isOk()).andReturn();
            var json = mapper.readTree(response.getResponse().getContentAsByteArray());
            if (!List.of("QUEUED", "RUNNING").contains(json.path("status").asText())) {
                return json;
            }
            Thread.sleep(30);
        }
        throw new AssertionError("Batch did not become terminal: " + id);
    }
}
