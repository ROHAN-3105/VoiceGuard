package com.voiceguard.evaluation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voiceguard.batch.BatchLimits;
import com.voiceguard.policy.PolicyRegistry;
import com.voiceguard.service.AuditService;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Component
public class StandaloneEvaluation {
    private final AuditService audit;
    private final PolicyRegistry registry;
    private final ObjectMapper mapper;
    private final ReportStore reports;
    private final Environment env;
    private final BatchLimits limits;

    public StandaloneEvaluation(AuditService audit, PolicyRegistry registry, ObjectMapper mapper, ReportStore reports,
                                Environment env, BatchLimits limits) {
        this.audit = audit;
        this.registry = registry;
        this.mapper = mapper;
        this.reports = reports;
        this.env = env;
        this.limits = limits;
    }

    public int run() throws IOException {
        long startedNanos = System.nanoTime();
        Instant started = Instant.now();
        String runId = DateTimeFormatter.ofPattern("uuuuMMdd'T'HHmmssSSSSSSSSS'Z'").withZone(ZoneOffset.UTC)
                .format(started) + "-" + UUID.randomUUID().toString().substring(0, 8);
        Path data = Path.of(env.getProperty("voiceguard.data-directory", "data"));
        List<String> datasets = Arrays.stream(env.getProperty("voiceguard.datasets", "sample").split(","))
                .map(String::strip).distinct().toList();
        if (datasets.stream().anyMatch(name -> !Set.of("sample", "development", "evaluation", "adversarial").contains(name))) {
            throw new IllegalArgumentException("Datasets must use the documented split names");
        }

        Map<String, EvaluationMetrics.Report> accuracy = new LinkedHashMap<>();
        int evaluated = 0;
        int evaluationErrors = 0;
        for (String dataset : datasets) {
            long datasetStarted = System.nanoTime();
            var report = evaluate(data, dataset);
            accuracy.put(dataset, report);
            evaluated += report.total();
            evaluationErrors += report.errors();
            System.out.printf("%s (%d calls) confirmed P=%s R=%s F1=%s. Escalation F1=%s. Reviews=%d errors=%d.%n",
                    dataset, report.total(), report.confirmation().precision(), report.confirmation().recall(),
                    report.confirmation().f1(), report.escalation().f1(), report.reviewRequired(), report.errors());
            System.out.printf("%s audit and scoring time: %.3f s.%n", dataset,
                    (System.nanoTime() - datasetStarted) / 1_000_000_000.0);
        }
        System.out.println("Accuracy report " + reports.write("accuracy", runId,
                new AccuracyRun(started, registry.revision(), accuracy)));

        int benchmarkErrors = 0;
        if (env.getProperty("voiceguard.run-benchmark", Boolean.class, true)) {
            List<Integer> sizes = Arrays.stream(env.getProperty("voiceguard.sizes", "100").split(","))
                    .map(String::strip).map(Integer::parseInt).distinct().toList();
            int repeats = env.getProperty("voiceguard.repeats", Integer.class, 1);
            if (sizes.size() > 10 || sizes.stream().anyMatch(size -> size < 1 || size > 1_000_000)
                    || repeats < 1 || repeats > 5) {
                throw new IllegalArgumentException("Workloads must be 1–1000000 calls with 1–5 repeats");
            }
            long seed = env.getProperty("voiceguard.seed", Long.class, 20261205L);
            int unsafe = env.getProperty("voiceguard.unsafe-percent", Integer.class, 35);
            var benchmark = new PerformanceBenchmark(audit).run(sizes, limits.workers(), limits.queueCapacity(),
                    seed, unsafe, repeats);
            for (var comparison : benchmark.results()) {
                benchmarkErrors += comparison.sequential().failed() + comparison.parallel().failed();
                System.out.printf("%,d calls trial %d: %.1f sequential vs %.1f parallel calls/s (%.2fx)%n",
                        comparison.calls(), comparison.trial(), comparison.sequential().callsPerSecond(),
                        comparison.parallel().callsPerSecond(), comparison.speedup());
            }
            System.out.println("Performance report " + reports.write("performance", runId,
                    new PerformanceRun(registry.revision(), benchmark)));
        }

        int errors = evaluationErrors + benchmarkErrors;
        System.out.println("Runtime invariant report " + reports.write("invariants", runId,
                new InvariantRun(started, registry.revision(), errors == 0 ? "VERIFIED" : "ERROR",
                        evaluated, evaluationErrors, benchmarkErrors,
                        List.of("Decision consistency", "Policy and speaker scope", "Exact evidence attribution",
                                "Explicit terminal audit errors"))));
        System.out.printf("Standalone evaluation and reporting time: %.3f s.%n",
                (System.nanoTime() - startedNanos) / 1_000_000_000.0);
        return errors == 0 ? 0 : 1;
    }

    private EvaluationMetrics.Report evaluate(Path data, String dataset) throws IOException {
        List<String> policies = registry.policies().stream().map(policy -> policy.id()).toList();
        var metrics = new EvaluationMetrics(policies);
        for (var example : EvaluationCorpus.read(mapper, data, dataset, policies)) {
            // Trust is enabled only for the operator-selected, local synthetic corpus.
            metrics.record(example.label(), audit.audit(example.call(), true));
        }
        return metrics.report();
    }

    public record AccuracyRun(Instant timestamp, String policyRevision, Map<String, EvaluationMetrics.Report> datasets) {}
    public record PerformanceRun(String policyRevision, PerformanceBenchmark.Report benchmark) {}
    public record InvariantRun(Instant timestamp, String policyRevision, String status, int evaluatedCalls,
                               int evaluationErrors, int benchmarkErrors, List<String> runtimeChecks) {}
}
