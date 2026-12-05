package com.voiceguard.batch;

import com.voiceguard.exception.InvalidTranscriptException;
import com.voiceguard.model.AuditMode;
import com.voiceguard.model.AuditResult;
import com.voiceguard.model.AuditStatus;
import com.voiceguard.model.CallTranscript;
import com.voiceguard.persistence.AuditArchive.BatchSlot;
import com.voiceguard.persistence.AuditExecution;
import com.voiceguard.persistence.BatchArchive;
import com.voiceguard.persistence.PersistenceFailure;
import com.voiceguard.semantic.SemanticAnalysisProperties;
import com.voiceguard.service.AuditService;
import jakarta.annotation.PreDestroy;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

@Service
public class AuditBatchService {
    private static final Logger LOG = LoggerFactory.getLogger(AuditBatchService.class);
    private final BatchLimits limits;
    private final AuditService audit;
    private final AuditExecution execution;
    private final BatchArchive archive;
    private final EnumMap<AuditMode, Lane> lanes = new EnumMap<>(AuditMode.class);
    private final HashMap<UUID, Job> jobs = new HashMap<>();
    private final ArrayDeque<UUID> retained = new ArrayDeque<>();
    private volatile boolean closing;

    public AuditBatchService(AuditService audit, BatchLimits limits) {
        this(audit, limits, 1, null, null);
    }

    @Autowired
    public AuditBatchService(AuditService audit, BatchLimits limits, SemanticAnalysisProperties semantic,
                             AuditExecution execution, ObjectProvider<BatchArchive> archive) {
        this(audit, limits, semantic.maxConcurrentRequests(), execution, archive.getIfAvailable());
    }

    private AuditBatchService(AuditService audit, BatchLimits limits, int inferenceSlots, AuditExecution execution,
                              BatchArchive archive) {
        this.audit = audit;
        this.limits = limits;
        this.execution = execution;
        this.archive = archive;
        lanes.put(AuditMode.STANDARD, new Lane(limits.workers(), limits));
        lanes.put(AuditMode.HYBRID, new Lane(Math.min(limits.workers(), inferenceSlots), limits));
    }

    @PostConstruct
    void recoverInterrupted() {
        if (archive != null) {
            archive.recoverInterrupted();
        }
    }

    public Summary submit(List<BatchInput.Entry> entries) {
        return submit(entries, AuditMode.STANDARD);
    }

    public Summary submit(List<BatchInput.Entry> entries, AuditMode mode) {
        return submit(entries, mode, null);
    }

    public Summary submit(List<BatchInput.Entry> entries, AuditMode mode, String idempotencyKey) {
        if (entries.isEmpty() || entries.size() > limits.maxCalls()) {
            throw new BatchException(HttpStatus.BAD_REQUEST, "INVALID_BATCH_SIZE", "Provide a batch within the call limit.");
        }
        if (idempotencyKey != null && (idempotencyKey.isBlank() || idempotencyKey.length() > 128)) {
            throw new BatchException(HttpStatus.BAD_REQUEST, "INVALID_IDEMPOTENCY_KEY", "Use a key of 1 to 128 characters.");
        }
        var request = archive == null ? null : execution.batchRequest(entries, mode, idempotencyKey);
        var job = new Job(entries.size(), mode);
        var lane = lanes.get(mode);
        var ids = new HashSet<String>();
        var accepted = new ArrayList<Work>();
        var admissions = new ArrayList<BatchArchive.Admission>();
        for (int index = 0; index < entries.size(); index++) {
            var entry = entries.get(index);
            String reason = rejection(entry, ids);
            admissions.add(new BatchArchive.Admission(index, entry.callId(), reason));
            if (reason == null) {
                accepted.add(new Work(index, entry.transcript()));
            } else {
                job.record(new Item(index, entry.callId(), ItemStatus.REJECTED, null, reason));
            }
        }
        synchronized (this) {
            if (archive != null) {
                var existing = archive.existing(request.key(), request.hash());
                if (existing != null) {
                    return existing;
                }
            }
            if (closing || lane.active >= limits.maxActiveJobs()) {
                throw new BatchException(HttpStatus.TOO_MANY_REQUESTS, "BATCH_CAPACITY", "Active job capacity is full.");
            }
            if (archive != null) {
                try {
                    archive.create(job.id, mode, request.key(), request.hash(), admissions);
                } catch (RuntimeException exception) {
                    if (request.key() != null && AuditExecution.duplicateKey(exception)) {
                        var existing = archive.existing(request.key(), request.hash());
                        if (existing != null) {
                            return existing;
                        }
                    }
                    throw exception;
                }
            }
            jobs.put(job.id, job);
            lane.active++;
            try {
                lane.coordinator.execute(() -> run(lane, job, entries, accepted));
            } catch (RejectedExecutionException exception) {
                lane.active--;
                jobs.remove(job.id);
                finishArchive(job.id, "BATCH_INTERRUPTED");
                throw new BatchException(HttpStatus.TOO_MANY_REQUESTS, "BATCH_CAPACITY", "Batch queue is unavailable.");
            }
            return job.summary();
        }
    }

    private void run(Lane lane, Job job, List<BatchInput.Entry> entries, List<Work> accepted) {
        job.start();
        var tasks = new ArrayList<CompletableFuture<Void>>();
        String pendingReason = "BATCH_INTERRUPTED";
        try {
            if (archive != null) {
                archive.start(job.id);
            }
            for (var work : accepted) {
                if (interruptOnShutdown(job)) {
                    break;
                }
                tasks.add(lane.workers.submit(() -> auditItem(job, work))
                        .handle((result, error) -> {
                            job.record(outcome(job, work, result, error));
                            return null;
                        }));
                if (tasks.size() == lane.window) {
                    drain(tasks);
                }
            }
        } catch (RuntimeException exception) {
            pendingReason = archive == null ? "BATCH_INTERRUPTED" : "PERSISTENCE_UNAVAILABLE";
            LOG.warn("Batch execution interrupted ({})", exception.getClass().getSimpleName());
        } finally {
            drain(tasks);
            finishArchive(job.id, job.persistenceFailed ? "PERSISTENCE_UNAVAILABLE" : pendingReason);
            synchronized (this) {
                job.finish(entries);
                lane.active--;
                if (archive != null) {
                    jobs.remove(job.id);
                } else {
                    retained.addLast(job.id);
                    while (retained.size() > limits.maxRetainedJobs()) {
                        jobs.remove(retained.removeFirst());
                    }
                }
            }
        }
    }

    private AuditResult auditItem(Job job, Work work) {
        if (interruptOnShutdown(job)) {
            return null;
        }
        if (archive != null) {
            return execution.audit(work.transcript(), false, job.mode, new BatchSlot(job.id, work.index())).result();
        }
        return job.mode == AuditMode.STANDARD ? audit.audit(work.transcript(), false)
                : audit.audit(work.transcript(), false, job.mode);
    }

    private boolean interruptOnShutdown(Job job) {
        return closing && (archive != null || job.mode == AuditMode.HYBRID);
    }

    private Item outcome(Job job, Work work, AuditResult result, Throwable error) {
        String callId = work.transcript().callId();
        if (result != null) {
            return result.status() == AuditStatus.ERROR
                    ? new Item(work.index(), callId, ItemStatus.FAILED, result, "AUDIT_FAILED")
                    : new Item(work.index(), callId, ItemStatus.COMPLETED, result, null);
        }
        Throwable cause = error instanceof java.util.concurrent.CompletionException ? error.getCause() : error;
        boolean conflict = cause instanceof PersistenceFailure failure && failure.code().equals("CALL_ID_CONFLICT");
        ItemStatus status = conflict ? ItemStatus.REJECTED : ItemStatus.FAILED;
        String reason = conflict ? "CALL_ID_CONFLICT"
                : cause == null ? "BATCH_INTERRUPTED" : archive == null ? "AUDIT_FAILED" : "PERSISTENCE_UNAVAILABLE";
        if (archive != null) {
            try {
                archive.fail(job.id, work.index(), status, reason);
            } catch (RuntimeException exception) {
                job.persistenceFailed = true;
                LOG.warn("Could not persist a batch item outcome ({})", exception.getClass().getSimpleName());
            }
        }
        return new Item(work.index(), callId, status, null, reason);
    }

    private void finishArchive(UUID id, String reason) {
        if (archive != null) {
            try {
                archive.finish(id, reason);
            } catch (RuntimeException exception) {
                LOG.warn("Could not finalize a persisted batch ({})", exception.getClass().getSimpleName());
            }
        }
    }

    private String rejection(BatchInput.Entry entry, HashSet<String> ids) {
        if (entry.callId() != null && !ids.add(entry.callId())) {
            return "DUPLICATE_CALL_ID";
        }
        if (entry.error() != null) {
            return entry.error();
        }
        CallTranscript call = entry.transcript();
        try {
            audit.validate(call, false);
        } catch (InvalidTranscriptException exception) {
            return "INVALID_TRANSCRIPT";
        }
        if (call.transcript().size() > limits.maxTurns()
                || call.transcript().stream().anyMatch(turn -> turn.text().length() > limits.maxTextLength())) {
            return "TRANSCRIPT_LIMIT";
        }
        return null;
    }

    private void drain(List<CompletableFuture<Void>> tasks) {
        // Each handler records its terminal outcome, independently of other inputs.
        for (var task : tasks) {
            task.join();
        }
        tasks.clear();
    }

    public synchronized Summary status(UUID id) {
        if (archive != null) {
            return durableStatus(id);
        }
        return lookup(id).summary();
    }

    public synchronized Page results(UUID id, int page, int size) {
        if (page < 0 || size < 1 || size > 100) {
            throw new BatchException(HttpStatus.BAD_REQUEST, "INVALID_PAGE", "Use page >= 0 and size between 1 and 100.");
        }
        if (archive != null) {
            durableStatus(id);
            return archive.page(id, page, size);
        }
        return lookup(id).page(page, size);
    }

    private Summary durableStatus(UUID id) {
        var summary = archive.status(id);
        Job local = jobs.get(id);
        if ((summary.status() == JobStatus.QUEUED || summary.status() == JobStatus.RUNNING)
                && (local == null || local.terminal())) {
            archive.finish(id, "PERSISTENCE_UNAVAILABLE");
            return archive.status(id);
        }
        return summary;
    }

    private Job lookup(UUID id) {
        var job = jobs.get(id);
        if (job == null) {
            throw new BatchException(HttpStatus.NOT_FOUND, "BATCH_NOT_FOUND", "Batch is unknown or has expired.");
        }
        return job;
    }

    @PreDestroy
    public void close() {
        synchronized (this) {
            closing = true;
        }
        lanes.values().forEach(lane -> lane.coordinator.shutdown());
        for (Lane lane : lanes.values()) {
            lane.coordinator.close();
            lane.workers.close();
        }
    }

    public enum JobStatus { QUEUED, RUNNING, COMPLETED, COMPLETED_WITH_ERRORS, FAILED }
    public enum ItemStatus { COMPLETED, REJECTED, FAILED }

    public record Item(int index, String callId, ItemStatus status, AuditResult audit, String error, Long auditId) {
        public Item(int index, String callId, ItemStatus status, AuditResult audit, String error) {
            this(index, callId, status, audit, error, null);
        }
    }

    public record Summary(UUID batchId, JobStatus status, int totalSubmittedCalls, int acceptedCalls,
                          int rejectedCalls, int completedCalls, int failedCalls, int passedCalls,
                          int violationCount, int reviewRequiredCount, int progressPercentage, long durationMillis,
                          AuditMode auditMode, int semanticIncompleteCount) {}

    public record Page(UUID batchId, int page, int size, int totalElements, List<Item> items) {}
    private record Work(int index, CallTranscript transcript) {}

    private static final class Lane {
        private final AuditWorkers workers;
        private final ThreadPoolExecutor coordinator;
        private final int window;
        private int active;

        private Lane(int workerCount, BatchLimits limits) {
            workers = new AuditWorkers(workerCount, limits.queueCapacity());
            window = workerCount + limits.queueCapacity();
            coordinator = new ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS,
                    new ArrayBlockingQueue<>(limits.maxActiveJobs()),
                    Thread.ofPlatform().name("batch-coordinator-", 0).factory());
        }
    }

    private static final class Job {
        private final UUID id = UUID.randomUUID();
        private final Item[] items;
        private final AuditMode mode;
        private JobStatus status = JobStatus.QUEUED;
        private long started;
        private long ended;
        private volatile boolean persistenceFailed;
        private int rejected, completed, failed, passed, violations, review, semanticIncomplete;

        private Job(int size, AuditMode mode) {
            items = new Item[size];
            this.mode = mode;
        }

        private synchronized void start() {
            started = System.nanoTime();
            status = JobStatus.RUNNING;
        }

        private synchronized boolean terminal() {
            return ended != 0;
        }

        private synchronized void record(Item item) {
            items[item.index()] = item;
            if (item.audit() != null && item.audit().semanticStatus().incomplete(item.audit().auditMode())) {
                semanticIncomplete++;
            }
            switch (item.status()) {
                case REJECTED -> rejected++;
                case FAILED -> failed++;
                case COMPLETED -> {
                    completed++;
                    switch (item.audit().status()) {
                        case PASS -> passed++;
                        case VIOLATION -> violations++;
                        case REVIEW_REQUIRED -> review++;
                        case ERROR -> throw new IllegalStateException("Failed audit recorded as completed");
                    }
                }
            }
        }

        private synchronized void finish(List<BatchInput.Entry> entries) {
            for (int i = 0; i < items.length; i++) {
                if (items[i] == null) {
                    record(new Item(i, entries.get(i).callId(), ItemStatus.FAILED, null, "BATCH_INTERRUPTED"));
                }
            }
            ended = System.nanoTime();
            status = completed == 0 ? JobStatus.FAILED
                    : failed + rejected > 0 ? JobStatus.COMPLETED_WITH_ERRORS : JobStatus.COMPLETED;
        }

        private synchronized Summary summary() {
            int terminal = rejected + completed + failed;
            long duration = started == 0 ? 0 : (ended == 0 ? System.nanoTime() : ended) - started;
            return new Summary(id, status, items.length, items.length - rejected, rejected, completed, failed, passed, violations,
                    review, terminal * 100 / items.length, TimeUnit.NANOSECONDS.toMillis(duration), mode, semanticIncomplete);
        }

        private synchronized Page page(int page, int size) {
            int from = (int) Math.min((long) page * size, items.length);
            int to = Math.min(from + size, items.length);
            return new Page(id, page, size, items.length,
                    IntStream.range(from, to).mapToObj(i -> items[i]).filter(item -> item != null).toList());
        }
    }
}
