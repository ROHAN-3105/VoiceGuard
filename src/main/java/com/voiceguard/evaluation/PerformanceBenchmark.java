package com.voiceguard.evaluation;

import com.voiceguard.batch.AuditWorkers;
import com.voiceguard.model.AuditStatus;
import com.voiceguard.model.CallTranscript;
import com.voiceguard.service.AuditService;

import java.lang.management.ManagementFactory;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

public final class PerformanceBenchmark {
    private final AuditService audit;

    public PerformanceBenchmark(AuditService audit) {
        this.audit = audit;
    }

    public Report run(List<Integer> sizes, int workers, int queue, long seed, int unsafePercent, int repeats) {
        int chunkSize = Math.max(16, workers + queue);
        List<Comparison> results = new ArrayList<>();
        try (var pool = new AuditWorkers(workers, queue)) {
            Function<CallTranscript, CompletableFuture<Sample>> sequential = call ->
                    CompletableFuture.completedFuture(measure(call, System.nanoTime()));
            Function<CallTranscript, CompletableFuture<Sample>> parallel = call -> {
                long queued = System.nanoTime();
                return pool.submit(() -> measure(call, queued));
            };
            int warmup = 500;
            runOnce(warmup, chunkSize, seed, unsafePercent, sequential);
            runOnce(warmup, chunkSize, seed, unsafePercent, parallel);
            for (int size : sizes) {
                for (int trial = 1; trial <= repeats; trial++) {
                    Measurement one;
                    Measurement many;
                    if (trial % 2 == 1) {
                        one = runOnce(size, chunkSize, seed, unsafePercent, sequential);
                        many = runOnce(size, chunkSize, seed, unsafePercent, parallel);
                    } else {
                        many = runOnce(size, chunkSize, seed, unsafePercent, parallel);
                        one = runOnce(size, chunkSize, seed, unsafePercent, sequential);
                    }
                    results.add(new Comparison(size, trial, one, many, many.callsPerSecond() / one.callsPerSecond()));
                }
            }
            return new Report(Instant.now(), System.getProperty("java.runtime.version"), System.getProperty("java.vm.name"),
                    ManagementFactory.getRuntimeMXBean().getInputArguments(), System.getProperty("os.name"),
                    System.getProperty("os.version"), System.getProperty("os.arch"),
                    Runtime.getRuntime().availableProcessors(), Runtime.getRuntime().maxMemory(),
                    workers, queue, chunkSize, seed, unsafePercent, warmup, results);
        }
    }

    private Measurement runOnce(int size, int chunkSize, long seed, int unsafePercent,
                                Function<CallTranscript, CompletableFuture<Sample>> run) {
        var generator = new StressWorkload(seed, unsafePercent);
        long[] service = new long[size];
        long[] endToEnd = new long[size];
        long generation = 0;
        long processing = 0;
        long sampledHeap = usedHeap();
        int failures = 0;
        for (int offset = 0; offset < size; offset += chunkSize) {
            int count = Math.min(chunkSize, size - offset);
            var calls = new ArrayList<CallTranscript>(count);
            long start = System.nanoTime();
            for (int i = 0; i < count; i++) {
                calls.add(generator.next());
            }
            generation += System.nanoTime() - start;
            start = System.nanoTime();
            var outcomes = calls.stream().map(run).toList();
            for (int i = 0; i < count; i++) {
                Sample result = outcomes.get(i).join();
                service[offset + i] = result.serviceNanos();
                endToEnd[offset + i] = result.endToEndNanos();
                if (result.failed()) {
                    failures++;
                }
            }
            processing += System.nanoTime() - start;
            sampledHeap = Math.max(sampledHeap, usedHeap());
        }
        return new Measurement(size, size - failures, failures, 0, processing / 1e6, generation / 1e6,
                1e9 * size / Math.max(processing, 1), sampledHeap, summarize(service), summarize(endToEnd));
    }

    private Sample measure(CallTranscript call, long queued) {
        long started = System.nanoTime();
        boolean failed;
        try {
            failed = audit.audit(call, false).status() == AuditStatus.ERROR;
        } catch (RuntimeException exception) {
            failed = true;
        }
        long finished = System.nanoTime();
        return new Sample(finished - started, finished - queued, failed);
    }

    private Latency summarize(long[] samples) {
        Arrays.sort(samples);
        return new Latency(Arrays.stream(samples).average().orElseThrow() / 1e6,
                percentile(samples, .50), percentile(samples, .95), percentile(samples, .99));
    }

    private double percentile(long[] samples, double fraction) {
        return samples[(int) Math.ceil(samples.length * fraction) - 1] / 1e6;
    }

    private long usedHeap() {
        Runtime runtime = Runtime.getRuntime();
        return runtime.totalMemory() - runtime.freeMemory();
    }

    private record Sample(long serviceNanos, long endToEndNanos, boolean failed) {}
    public record Latency(double meanMillis, double p50Millis, double p95Millis, double p99Millis) {}
    public record Measurement(int accepted, int completed, int failed, int rejected, double durationMillis,
                              double generationMillis, double callsPerSecond, long maxSampledHeapBytes,
                              Latency serviceLatency, Latency endToEndLatency) {}
    public record Comparison(int calls, int trial, Measurement sequential, Measurement parallel, double speedup) {}
    public record Report(Instant timestamp, String javaVersion, String jvm, List<String> jvmArguments, String os,
                         String osVersion, String architecture, int processors, long maxJvmHeapBytes, int workers,
                         int queueCapacity, int chunkSize, long seed, int unsafePercent, int warmupCallsPerMode,
                         List<Comparison> results) {}
}
