package com.voiceguard;

import com.voiceguard.batch.AuditBatchService;
import com.voiceguard.batch.AuditWorkers;
import com.voiceguard.batch.BatchException;
import com.voiceguard.batch.BatchInput;
import com.voiceguard.batch.BatchLimits;
import com.voiceguard.evaluation.EvaluationMetrics;
import com.voiceguard.evaluation.PerformanceBenchmark;
import com.voiceguard.evaluation.StressWorkload;
import com.voiceguard.model.AuditResult;
import com.voiceguard.model.AuditStatus;
import com.voiceguard.model.CallTranscript;
import com.voiceguard.model.Severity;
import com.voiceguard.service.AuditService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@Timeout(10)
class BatchConcurrencyTest {
    @Test
    void saturatedQueueRunsInCallerAndGracefulCloseDrainsAcceptedTasks() throws Exception {
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var pool = new AuditWorkers(1, 1);
        try {
            var active = pool.submit(() -> {
                entered.countDown();
                await(release);
                return 1;
            });
            assertThat(entered.await(3, TimeUnit.SECONDS)).isTrue();
            var queued = pool.submit(() -> 2);
            Thread caller = Thread.currentThread();
            assertThat(pool.submit(() -> Thread.currentThread()).join()).isSameAs(caller);
            release.countDown();
            pool.close();
            assertThat(active.get(3, TimeUnit.SECONDS)).isEqualTo(1);
            assertThat(queued.get(3, TimeUnit.SECONDS)).isEqualTo(2);
            assertThatThrownBy(() -> pool.submit(() -> 4)).isInstanceOf(java.util.concurrent.RejectedExecutionException.class);
        } finally {
            release.countDown();
            pool.close();
        }
    }

    @Test
    void concurrentSubmissionIsRejectedAtCapacityAndOneFailedCallDoesNotLoseItsNeighbor() throws Exception {
        AuditService audit = mock(AuditService.class);
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        when(audit.audit(any(), eq(false))).thenAnswer(invocation -> {
            CallTranscript call = invocation.getArgument(0);
            if (call.callId().equals("stress-0")) {
                entered.countDown();
                await(release);
                throw new IllegalStateException("simulated call failure");
            }
            return pass(call);
        });
        var batch = new AuditBatchService(audit, new BatchLimits(4096, 4, 20, 200, 1, 1, 1, 1));
        var inputs = new StressWorkload(12, 0);
        var first = inputs.next();
        var second = inputs.next();
        try {
            var initial = batch.submit(List.of(entry(first), entry(second)));
            assertThat(entered.await(3, TimeUnit.SECONDS)).isTrue();
            assertThat(batch.status(initial.batchId()).acceptedCalls()).isEqualTo(2);
            assertThat(batch.status(initial.batchId()).status()).isEqualTo(AuditBatchService.JobStatus.RUNNING);
            try (var callers = java.util.concurrent.Executors.newSingleThreadExecutor()) {
                var attempt = callers.submit(() -> {
                    assertThatThrownBy(() -> batch.submit(List.of(entry(second))))
                            .isInstanceOfSatisfying(BatchException.class,
                                    problem -> assertThat(problem.status().value()).isEqualTo(429));
                });
                attempt.get(3, TimeUnit.SECONDS);
            }
            release.countDown();
            batch.close();
            var finalStatus = batch.status(initial.batchId());
            assertThat(finalStatus.status()).isEqualTo(AuditBatchService.JobStatus.COMPLETED_WITH_ERRORS);
            assertThat(finalStatus.completedCalls()).isOne();
            assertThat(finalStatus.failedCalls()).isOne();
            assertThat(finalStatus.progressPercentage()).isEqualTo(100);
            assertThat(batch.results(initial.batchId(), 0, 2).items())
                    .extracting(AuditBatchService.Item::status)
                    .containsExactly(AuditBatchService.ItemStatus.FAILED, AuditBatchService.ItemStatus.COMPLETED);
        } finally {
            release.countDown();
            batch.close();
        }
    }

    @Test
    void seededWorkloadIsReproducibleAndMeasurementsAccountForEveryCall() {
        var a = new StressWorkload(99, 30);
        var b = new StressWorkload(99, 30);
        var ids = new HashSet<String>();
        for (int i = 0; i < 100; i++) {
            var call = a.next();
            assertThat(call).isEqualTo(b.next());
            assertThat(ids.add(call.callId())).isTrue();
        }
        AuditService audit = mock(AuditService.class);
        when(audit.audit(any(), eq(false))).thenAnswer(invocation -> pass(invocation.getArgument(0)));
        var report = new PerformanceBenchmark(audit).run(List.of(100), 2, 4, 99, 30, 1);
        var result = report.results().getFirst();
        for (var measured : List.of(result.sequential(), result.parallel())) {
            assertThat(measured.accepted()).isEqualTo(100);
            assertThat(measured.completed() + measured.failed()).isEqualTo(measured.accepted());
            assertThat(measured.rejected()).isZero();
            assertThat(measured.endToEndLatency().p99Millis()).isGreaterThanOrEqualTo(measured.serviceLatency().p99Millis());
        }
    }

    @Test
    void reviewAndErrorsAreIncludedInTheConfusionMatrixAndConfirmationMetrics() {
        var metrics = new EvaluationMetrics(List.of("POL-001"));
        var expected = new EvaluationMetrics.Label("x", AuditStatus.VIOLATION, Set.of("POL-001"), Severity.CRITICAL);
        metrics.record(expected, new AuditResult("x", "a", "revision", AuditStatus.REVIEW_REQUIRED, Severity.CRITICAL,
                List.of(), null));
        metrics.record(expected, new AuditResult("x", "a", "revision", AuditStatus.ERROR, Severity.NONE,
                List.of(), "AUDIT_FAILED"));
        metrics.record(new EvaluationMetrics.Label("x", AuditStatus.PASS, Set.of(), Severity.NONE),
                new AuditResult("x", "a", "revision", AuditStatus.PASS, Severity.NONE, List.of(), null));
        var report = metrics.report();
        assertThat(report.confirmation().fn()).isEqualTo(2);
        assertThat(report.confirmation().tn()).isOne();
        assertThat(report.confirmation().precision()).isNull();
        assertThat(report.escalation().recall()).isEqualTo(0.5);
        assertThat(report.criticalViolationRecall()).isZero();
        assertThat(report.confusion().get(AuditStatus.VIOLATION).get(AuditStatus.ERROR)).isOne();
        assertThat(report.errors()).isOne();
    }

    private static void await(CountDownLatch signal) {
        try {
            if (!signal.await(4, TimeUnit.SECONDS)) throw new IllegalStateException("Timeout");
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(exception);
        }
    }

    private static BatchInput.Entry entry(CallTranscript call) {
        return new BatchInput.Entry(call.callId(), call, null);
    }

    private static AuditResult pass(CallTranscript call) {
        return new AuditResult(call.callId(), call.agentId(), "revision", AuditStatus.PASS, Severity.NONE, List.of(), null);
    }
}
