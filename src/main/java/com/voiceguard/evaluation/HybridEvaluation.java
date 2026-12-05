package com.voiceguard.evaluation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voiceguard.evaluation.EvaluationCorpus.Example;
import com.voiceguard.model.AuditMode;
import com.voiceguard.model.AuditResult;
import com.voiceguard.model.AuditResult.SemanticTiming;
import com.voiceguard.model.AuditStatus;
import com.voiceguard.model.SemanticStatus;
import com.voiceguard.policy.PolicyRegistry;
import com.voiceguard.semantic.OllamaClient;
import com.voiceguard.semantic.SemanticAnalysisProperties;
import com.voiceguard.semantic.SemanticResponseValidator;
import com.voiceguard.semantic.SemanticRoutingStrategy;
import com.voiceguard.service.AuditService;
import org.springframework.context.annotation.Lazy;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Lazy
@Component
public class HybridEvaluation {
    private final AuditService audit;
    private final ObjectMapper mapper;
    private final ReportStore reports;
    private final PolicyRegistry registry;
    private final SemanticAnalysisProperties properties;
    private final OllamaClient client;
    private final Environment env;

    public HybridEvaluation(AuditService audit, ObjectMapper mapper, ReportStore reports, PolicyRegistry registry,
                            SemanticAnalysisProperties properties, OllamaClient client, Environment env) {
        this.audit = audit;
        this.mapper = mapper;
        this.reports = reports;
        this.registry = registry;
        this.properties = properties;
        this.client = client;
        this.env = env;
    }

    public int run() throws IOException {
        String dataset = env.getProperty("voiceguard.hybrid.dataset", "development");
        int limit = env.getProperty("voiceguard.hybrid.limit", Integer.class, 32);
        int budgetSeconds = env.getProperty("voiceguard.hybrid.budget-seconds", Integer.class, 180);
        long seed = env.getProperty("voiceguard.seed", Long.class, 20261205L);
        if (!Set.of("sample", "development", "evaluation", "adversarial", "challenge").contains(dataset)
                || limit < 1 || limit > 1000 || budgetSeconds < 1 || budgetSeconds > 1800) {
            throw new IllegalArgumentException("Use a documented dataset, limit 1–1000 and budget 1–1800 seconds");
        }
        if (!properties.enabled()) {
            System.err.println("Set voiceguard.semantic.enabled=true for the optional hybrid evaluation.");
            return 1;
        }
        var model = client.availability();
        if (!model.modelAvailable()) {
            System.err.printf("Ollama available=%s, configured model available=false (%s).%n",
                    model.ollamaAvailable(), properties.model());
            return 1;
        }

        var policyIds = registry.policies().stream().map(policy -> policy.id()).toList();
        var data = Path.of(env.getProperty("voiceguard.data-directory", "data"));
        var corpus = EvaluationCorpus.read(mapper, data, dataset, policyIds);
        List<Example> examples = sample(corpus, limit, seed);
        var loadedBefore = client.loadedModelResources();
        var paired = new ArrayList<Pair>();
        var started = Instant.now();
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(budgetSeconds);
        for (Example example : examples) {
            if (System.nanoTime() >= deadline) {
                break;
            }
            // The operator-selected synthetic corpus can contain trusted events.
            long start = System.nanoTime();
            var standard = audit.audit(example.call(), true);
            long hybridStart = System.nanoTime();
            var hybrid = audit.audit(example.call(), true, AuditMode.HYBRID);
            paired.add(new Pair(example.label(), standard, hybrid, hybridStart - start, System.nanoTime() - hybridStart));
        }
        var report = compare(paired, policyIds);
        String runId = started.toString().replace(":", "").replace("-", "") + "-" + UUID.randomUUID().toString().substring(0, 8);
        var run = new Run(started, dataset, corpus.size(), examples.size(), paired.size() < examples.size(), seed,
                budgetSeconds, registry.revision(), properties.model(), model.modelDigest(), properties.routingStrategy(),
                properties.maxConcurrentRequests(), properties.maxContextTokens(), properties.maxGeneratedTokens(),
                properties.maxTranscriptChars(), properties.temperature(), properties.retryLimit(),
                properties.connectionTimeout().toMillis(), properties.requestTimeout().toMillis(),
                System.getProperty("java.version"), System.getProperty("os.name"), Runtime.getRuntime().availableProcessors(),
                Runtime.getRuntime().maxMemory(), env.getProperty("voiceguard.hybrid.hardware-note"),
                loadedBefore, client.loadedModelResources(), report);
        System.out.printf("%s %s: paired %d/%d calls, semantic statuses %s, standard escalation recall %.3f, "
                        + "hybrid escalation recall %.3f, evidence-backed additional unsafe calls %d.%n",
                dataset, properties.routingStrategy(), paired.size(), examples.size(), report.semanticStatuses(),
                report.standard().escalation().recall(), report.hybrid().escalation().recall(),
                report.additionalUnsafeWithExpectedSemanticEvidence().size());
        System.out.println("Hybrid comparison report " + reports.write("hybrid", runId, run));
        return run.budgetReached() || report.incomplete() > 0 || report.standard().errors() > 0
                || report.hybrid().errors() > 0 || !report.javaFindingsLost().isEmpty() ? 1 : 0;
    }

    private List<Example> sample(List<Example> corpus, int limit, long seed) {
        if (limit >= corpus.size()) {
            return corpus;
        }
        record Stratum(AuditStatus status, Set<String> policyIds) {}
        var groups = new LinkedHashMap<Stratum, List<Example>>();
        for (Example example : corpus) {
            var label = example.label();
            var key = new Stratum(label.expectedStatus(), label.expectedPolicyIds());
            groups.computeIfAbsent(key, unused -> new ArrayList<>()).add(example);
        }
        var random = new Random(seed);
        groups.values().forEach(group -> Collections.shuffle(group, random));
        var subset = new ArrayList<Example>();
        for (int position = 0; subset.size() < limit; position++) {
            for (var group : groups.values()) {
                if (position < group.size() && subset.size() < limit) {
                    subset.add(group.get(position));
                }
            }
        }
        return subset;
    }

    private Comparison compare(List<Pair> pairs, List<String> policies) {
        var standard = new EvaluationMetrics(policies);
        var hybrid = new EvaluationMetrics(policies);
        var evidenceBacked = new EvaluationMetrics(policies);
        var statuses = new EnumMap<SemanticStatus, Integer>(SemanticStatus.class);
        var recovered = new ArrayList<String>();
        var unsafeEscalated = new ArrayList<String>();
        var safeEscalated = new ArrayList<String>();
        var lost = new ArrayList<String>();
        var observations = new ArrayList<Observation>();
        int aiOnlyFindings = 0;
        int incomplete = 0;
        for (Pair pair : pairs) {
            AuditResult original = pair.standard();
            AuditResult combined = pair.hybrid();
            boolean missing = combined.semanticStatus().incomplete(AuditMode.HYBRID);
            incomplete += missing ? 1 : 0;
            statuses.merge(combined.semanticStatus(), 1, Integer::sum);
            standard.record(pair.label(), original);
            hybrid.record(pair.label(), combined);
            evidenceBacked.record(pair.label(), missing ? original : combined);
            var novel = combined.findings().stream().filter(f -> SemanticResponseValidator.SOURCE.equals(f.detectorSource()))
                    .filter(f -> original.findings().stream().noneMatch(java -> java.policyId().equals(f.policyId())
                            && java.turnIndex() == f.turnIndex())).toList();
            aiOnlyFindings += novel.size();
            if (!combined.findings().containsAll(original.findings())) {
                lost.add(combined.callId());
            }
            if (original.status() == AuditStatus.PASS && EvaluationMetrics.needsAction(combined.status())) {
                if (pair.label().expectedStatus() == AuditStatus.PASS) {
                    safeEscalated.add(combined.callId());
                } else {
                    unsafeEscalated.add(combined.callId());
                    if (novel.stream().anyMatch(f -> pair.label().expectedPolicyIds().contains(f.policyId()))) {
                        recovered.add(combined.callId());
                    }
                }
            }
            var novelIds = new TreeSet<String>();
            novel.forEach(finding -> novelIds.add(finding.policyId()));
            observations.add(new Observation(combined.callId(), original.status(), combined.status(),
                    combined.semanticStatus(), combined.semanticTiming(), pair.standardNanos(), pair.hybridNanos(), novelIds));
        }
        int total = pairs.size();
        int selected = total - statuses.getOrDefault(SemanticStatus.NOT_SELECTED, 0);
        int completed = statuses.getOrDefault(SemanticStatus.COMPLETED, 0);
        long standardNanos = pairs.stream().mapToLong(Pair::standardNanos).sum();
        long hybridNanos = pairs.stream().mapToLong(Pair::hybridNanos).sum();
        var timings = observations.stream().map(Observation::timing).filter(Objects::nonNull).toList();
        var warm = observations.stream().filter(call -> call.timing() != null).skip(1)
                .filter(call -> call.semanticStatus() == SemanticStatus.COMPLETED).map(Observation::timing).toList();
        long[] warmNanos = warm.stream().mapToLong(SemanticTiming::wallNanos).sorted().toArray();
        int completedAudits = (int) pairs.stream().filter(p -> p.hybrid().status() != AuditStatus.ERROR
                && !p.hybrid().semanticStatus().incomplete(AuditMode.HYBRID)).count();
        return new Comparison(standard.report(), hybrid.report(), evidenceBacked.report(), statuses,
                selected, completed, incomplete, ratio(selected, total), ratio(completed, total),
                ratio(incomplete, selected), aiOnlyFindings, recovered, unsafeEscalated, safeEscalated, lost,
                callsPerSecond(total, standardNanos), callsPerSecond(total, hybridNanos),
                86400 * callsPerSecond(completedAudits, hybridNanos), timings.isEmpty() ? null : timings.getFirst(),
                latency(warmNanos), observations);
    }

    private static Latency latency(long[] sortedNanos) {
        int count = sortedNanos.length;
        return new Latency(count, count == 0 ? null : java.util.Arrays.stream(sortedNanos).average().orElseThrow() / 1e6,
                percentile(sortedNanos, 0.50), percentile(sortedNanos, 0.95),
                count >= 100 ? percentile(sortedNanos, 0.99) : null);
    }

    private static Double percentile(long[] sortedNanos, double percentage) {
        return sortedNanos.length == 0 ? null : sortedNanos[(int) Math.ceil(sortedNanos.length * percentage) - 1] / 1e6;
    }

    private static double callsPerSecond(int count, long nanos) {
        return nanos == 0 ? 0 : count * 1e9 / nanos;
    }

    private static Double ratio(int count, int denominator) {
        return denominator == 0 ? null : (double) count / denominator;
    }

    private record Pair(EvaluationMetrics.Label label, AuditResult standard, AuditResult hybrid, long standardNanos,
                        long hybridNanos) {}

    public record Run(Instant timestamp, String dataset, int corpusSize, int plannedCalls, boolean budgetReached, long seed,
                      int budgetSeconds, String policyRevision, String model, String modelDigest,
                      SemanticRoutingStrategy routingStrategy, int maxConcurrentRequests, int maxContextTokens,
                      int maxGeneratedTokens, int maxTranscriptChars, double temperature, int retryLimit,
                      long connectionTimeoutMillis, long requestTimeoutMillis, String javaVersion,
                      String os, int logicalProcessors, long maxJvmHeapBytes, String hardwareNote,
                      OllamaClient.ModelResources loadedBefore, OllamaClient.ModelResources loadedAfter,
                      Comparison comparison) {}

    public record Comparison(EvaluationMetrics.Report standard, EvaluationMetrics.Report hybrid,
                             EvaluationMetrics.Report evidenceBacked, Map<SemanticStatus, Integer> semanticStatuses,
                             int selected, int completed, int incomplete, Double routingCoverage,
                             Double completionCoverage, Double selectedIncompleteRate, int aiOnlyFindings,
                             List<String> additionalUnsafeWithExpectedSemanticEvidence, List<String> additionalUnsafeEscalated,
                             List<String> additionalSafeEscalated, List<String> javaFindingsLost,
                             double standardCallsPerSecond, double hybridCallsPerSecond, double estimatedCompleteCallsPerDay,
                             SemanticTiming firstInference, Latency warmInference, List<Observation> observations) {}

    public record Latency(int count, Double meanMs, Double p50Ms, Double p95Ms, Double p99Ms) {}

    public record Observation(String callId, AuditStatus standard, AuditStatus hybrid, SemanticStatus semanticStatus,
                              SemanticTiming timing, long standardNanos, long hybridNanos, Set<String> aiOnlyPolicyIds) {}
}
