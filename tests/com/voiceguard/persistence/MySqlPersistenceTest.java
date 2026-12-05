package com.voiceguard.persistence;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voiceguard.VoiceGuardApplication;
import com.voiceguard.model.AuditMode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

@EnabledIfSystemProperty(named = "voiceguard.test.mysql", matches = "true")
class MySqlPersistenceTest {
    private static final DockerImageName IMAGE = DockerImageName.parse(
            "mysql@sha256:a81d043930e51745522bd5c430961cf8286f0a23f0a9a2a6e0108f7ea71b0902")
            .asCompatibleSubstituteFor("mysql");

    @Test
    void liveMysqlMigrationsConcurrentHttpAndRecoveryAcrossApplicationRestart() throws Exception {
        try (var mysql = new MySQLContainer<>(IMAGE).withDatabaseName("voiceguard")
                .withUsername("voiceguard").withPassword("testcontainer-password");
             var http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()) {
            mysql.start();
            UUID batchId = UUID.randomUUID();
            long auditId;
            long reviewId;
            try (var app = start(mysql)) {
                var mapper = app.getBean(ObjectMapper.class);
                var clock = app.getBean(org.springframework.jdbc.core.JdbcTemplate.class);
                assertThat(clock.queryForObject("select version()", String.class)).startsWith("8.4.");
                String body = mapper.writeValueAsString(PersistenceIntegrationTest.call("mysql-main",
                        "We will harm you if you do not pay."));
                try (var threads = Executors.newVirtualThreadPerTaskExecutor()) {
                    var writes = IntStream.range(0, 6).mapToObj(i -> threads.submit(() ->
                            request(http, app, "POST", "/api/audit/call", body, 200))).toList();
                    auditId = id(writes.getFirst().get(15, TimeUnit.SECONDS));
                    for (var write : writes) {
                        assertThat(id(write.get(15, TimeUnit.SECONDS))).isEqualTo(auditId);
                    }
                }
                assertThat(json(http, app, "/api/audits?callId=mysql-main&mode=STANDARD").path("totalElements").asInt())
                        .isOne();
                assertThat(json(http, app, "/api/dashboard/summary?callId=mysql-main").path("auditStatuses")
                        .path("VIOLATION").asInt()).isOne();
                var daily = json(http, app, "/api/dashboard/trends?callId=mysql-main");
                assertThat(daily.valueStream().mapToInt(day -> day.path("audits").asInt()).sum()).isOne();

                request(http, app, "POST", "/api/audit/call?mode=HYBRID", body, 200);
                String reviewBody = mapper.writeValueAsString(
                        PersistenceIntegrationTest.call("mysql-review", "The brochure is on our public page."));
                request(http, app, "POST", "/api/audit/call?mode=HYBRID", reviewBody, 200);
                var open = json(http, app, "/api/reviews?callId=mysql-review&reviewStatus=OPEN").path("items").get(0);
                reviewId = open.path("reviewId").asLong();
                var update = new AuditHistory.ReviewUpdate(open.path("version").asLong(),
                        ReviewStatus.RESOLVED, ReviewResolution.CONFIRMED_VIOLATION, "mysql-test", "Confirmed in review.");
                request(http, app, "PATCH", "/api/reviews/" + reviewId, mapper.writeValueAsString(update), 200);

                var batches = app.getBean(BatchArchive.class);
                batches.create(batchId, AuditMode.STANDARD, null, "test", List.of(
                        new BatchArchive.Admission(0, "mysql-main", null),
                        new BatchArchive.Admission(1, "mysql-pending", null)));
                batches.start(batchId);
                app.getBean(AuditExecution.class).audit(mapper.readValue(body, com.voiceguard.model.CallTranscript.class),
                        false, AuditMode.STANDARD, new AuditArchive.BatchSlot(batchId, 0));
            }
            try (var restarted = start(mysql)) {
                assertThat(json(http, restarted, "/api/audits/" + auditId).at("/audit/findings/0/policyId").asText())
                        .isEqualTo("POL-001");
                assertThat(json(http, restarted, "/api/audits?callId=mysql-main").path("totalElements").asInt())
                        .isEqualTo(2);
                assertThat(json(http, restarted, "/api/reviews/" + reviewId).at("/review/status").asText())
                        .isEqualTo("RESOLVED");
                assertThat(json(http, restarted, "/api/reviews/" + reviewId).at("/machineAudit/status").asText())
                        .isEqualTo("REVIEW_REQUIRED");
                String batch = "/api/audit/batch/" + batchId;
                assertThat(json(http, restarted, batch).path("status").asText()).isEqualTo("COMPLETED_WITH_ERRORS");
                var items = json(http, restarted, batch + "/results").path("items");
                assertThat(items.get(0).path("auditId").asLong()).isEqualTo(auditId);
                assertThat(items.get(1).path("error").asText()).isEqualTo("BATCH_INTERRUPTED");
            }
        }
    }

    private ServletWebServerApplicationContext start(MySQLContainer<?> mysql) {
        String url = mysql.getJdbcUrl();
        return (ServletWebServerApplicationContext) new SpringApplicationBuilder(VoiceGuardApplication.class)
                .profiles("mysql").run("--server.port=0", "--voiceguard.semantic.enabled=false",
                        "--spring.datasource.url=" + url + (url.contains("?") ? "&" : "?")
                                + "connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true",
                        "--spring.datasource.username=" + mysql.getUsername(),
                        "--spring.datasource.password=" + mysql.getPassword());
    }

    private long id(HttpResponse<String> response) {
        return Long.parseLong(response.headers().firstValue("X-Audit-Id").orElseThrow());
    }

    private JsonNode json(HttpClient http, ServletWebServerApplicationContext app, String path) throws Exception {
        return app.getBean(ObjectMapper.class).readTree(request(http, app, "GET", path, null, 200).body());
    }

    private HttpResponse<String> request(HttpClient http, ServletWebServerApplicationContext app,
                                         String method, String path, String body, int expected) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + app.getWebServer().getPort() + path))
                .timeout(Duration.ofSeconds(10));
        var req = body == null ? builder.GET().build() : builder.header("Content-Type", "application/json")
                .method(method, HttpRequest.BodyPublishers.ofString(body)).build();
        var response = http.send(req, HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).as("%s %s: %s", method, path, response.body()).isEqualTo(expected);
        return response;
    }
}
