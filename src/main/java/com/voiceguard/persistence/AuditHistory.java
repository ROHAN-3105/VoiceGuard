package com.voiceguard.persistence;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voiceguard.model.*;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.TypedQuery;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

@Service
@ConditionalOnProperty(name = "voiceguard.persistence.enabled", havingValue = "true")
@Transactional(readOnly = true)
public class AuditHistory {
    private static final String AUDITS = " from StoredAudit a join a.call c";
    private static final String FINDINGS = " from StoredFinding f join f.audit a join a.call c";
    private static final String REVIEWS = " from ReviewCase r join r.audit a join a.call c";
    private final EntityManager em;
    private final ObjectMapper mapper;

    public AuditHistory(EntityManager em, ObjectMapper mapper) {
        this.em = em;
        this.mapper = mapper;
    }

    public Page<CallSummary> calls(Filter filter, PageRequest page) {
        var where = callFilters(filter);
        var criteria = auditFilters(filter);
        if (!criteria.conditions.isEmpty()) {
            where.add("exists (select a.id from StoredAudit a where a.call = c and "
                    + String.join(" and ", criteria.conditions) + ")");
            where.parameters.putAll(criteria.parameters);
        }
        return page("select c", " from StoredCall c", "", where, "c.createdAt", "c.key", page,
                StoredCall.class, this::callSummary);
    }

    public CallDetail call(String callId) {
        var call = em.find(StoredCall.class, ContentDigest.of(mapper, callId));
        if (call == null || !call.callId.equals(callId)) {
            throw missing("CALL_NOT_FOUND");
        }
        return new CallDetail(call.createdAt, call.transcript(metadata(call)));
    }

    public Page<AuditSummary> audits(Filter filter, PageRequest page) {
        return page("select a", AUDITS, " from StoredAudit a join fetch a.call c",
                filters(filter), "a.createdAt", "a.id", page, StoredAudit.class, this::auditSummary);
    }

    public AuditDetail audit(long id) {
        var audit = em.find(StoredAudit.class, id);
        if (audit == null) {
            throw missing("AUDIT_NOT_FOUND");
        }
        return new AuditDetail(audit.id, audit.createdAt, audit.result());
    }

    public Page<Finding> findings(Filter filter, PageRequest page) {
        return page("select f", FINDINGS, " from StoredFinding f join fetch f.audit a join fetch a.call c",
                findingFilters(filter), "a.createdAt", "f.id", page, StoredFinding.class,
                finding -> new Finding(finding.id, auditSummary(finding.audit), finding.value()));
    }

    public DashboardSummary dashboard(Filter filter) {
        var where = filters(filter);
        var counts = new EnumMap<AuditStatus, Long>(AuditStatus.class);
        for (AuditStatus status : AuditStatus.values()) {
            counts.put(status, 0L);
        }
        query("select a.status, count(a)" + AUDITS + where.clause() + " group by a.status",
                Object[].class, where).getResultList().forEach(row -> counts.put((AuditStatus) row[0], (Long) row[1]));
        long calls = query("select count(distinct c.key)" + AUDITS + where.clause(), Long.class, where).getSingleResult();
        var byFinding = findingFilters(filter);
        long findings = query("select count(f)" + FINDINGS + byFinding.clause(), Long.class, byFinding).getSingleResult();
        where.add("r.status <> :resolved", "resolved", ReviewStatus.RESOLVED);
        long openReviews = query("select count(r)" + REVIEWS + where.clause(), Long.class, where).getSingleResult();
        return new DashboardSummary(calls, counts.values().stream().mapToLong(Long::longValue).sum(), counts,
                findings, openReviews, audits(filter, new PageRequest(0, 5, Sort.NEWEST)).items());
    }

    public List<PolicyCount> policies(Filter filter) {
        var where = findingFilters(filter);
        return query("select f.policyId, count(f), count(distinct a.id)" + FINDINGS + where.clause()
                        + " group by f.policyId order by count(f) desc, f.policyId",
                Object[].class, where).getResultList().stream()
                .map(row -> new PolicyCount((String) row[0], (Long) row[1], (Long) row[2])).toList();
    }

    public List<Trend> trends(Filter filter) {
        var requested = filter == null ? Filter.EMPTY : filter;
        Instant to = requested.to() == null ? LocalDate.now(ZoneOffset.UTC).plusDays(1)
                .atStartOfDay(ZoneOffset.UTC).toInstant() : requested.to();
        Instant from = requested.from() == null ? to.minus(30, ChronoUnit.DAYS) : requested.from();
        if (!from.isBefore(to) || to.isAfter(from.plus(366, ChronoUnit.DAYS))) {
            throw new PersistenceFailure(HttpStatus.BAD_REQUEST, "INVALID_DATE_RANGE", "Use a date range up to 366 days.");
        }
        var bounded = new Filter(requested.q(), requested.callId(), requested.agentId(), requested.status(),
                requested.severity(), requested.policyId(), requested.mode(), from, to);
        var where = filters(bounded);
        var counts = new LinkedHashMap<LocalDate, EnumMap<AuditStatus, Long>>();
        for (LocalDate day = from.atOffset(ZoneOffset.UTC).toLocalDate();
             day.isBefore(to.atOffset(ZoneOffset.UTC).toLocalDate().plusDays(1))
                     && day.atStartOfDay(ZoneOffset.UTC).toInstant().isBefore(to); day = day.plusDays(1)) {
            var statuses = new EnumMap<AuditStatus, Long>(AuditStatus.class);
            for (AuditStatus status : AuditStatus.values()) {
                statuses.put(status, 0L);
            }
            counts.put(day, statuses);
        }
        String utcDate = "cast(a.createdAt as LocalDate)";
        query("select " + utcDate + ", a.status, count(a)" + AUDITS + where.clause()
                        + " group by " + utcDate + ", a.status", Object[].class, where).getResultList()
                .forEach(row -> counts.get((LocalDate) row[0]).put((AuditStatus) row[1], (Long) row[2]));
        return counts.entrySet().stream().map(entry -> new Trend(entry.getKey(),
                entry.getValue().values().stream().mapToLong(Long::longValue).sum(), entry.getValue())).toList();
    }

    public Page<ReviewSummary> reviews(Filter filter, ReviewStatus reviewStatus, PageRequest page) {
        var where = filters(filter);
        where.add("r.status = :reviewStatus", "reviewStatus", reviewStatus);
        return page("select r", REVIEWS, " from ReviewCase r join fetch r.audit a join fetch a.call c", where,
                "r.updatedAt", "r.id", page, ReviewCase.class, this::reviewSummary);
    }

    public ReviewDetail review(long id) {
        var review = review(id, LockModeType.NONE);
        var audit = (StoredAudit) org.hibernate.Hibernate.unproxy(review.audit);
        return new ReviewDetail(reviewSummary(review), audit.result(), history(id, new PageRequest(0, 25, Sort.NEWEST)));
    }

    public Page<ReviewEntry> history(long id, PageRequest page) {
        review(id, LockModeType.NONE);
        var where = new Where();
        where.add("h.review.id = :reviewId", "reviewId", id);
        return page("select h", " from ReviewHistory h", "", where, "h.createdAt", "h.id", page,
                ReviewHistory.class, h -> new ReviewEntry(h.id, h.status, h.resolution, h.reviewer, h.note, h.createdAt));
    }

    @Transactional
    public ReviewSummary updateReview(long id, ReviewUpdate update) {
        var review = review(id, LockModeType.PESSIMISTIC_WRITE);
        if (review.version != update.version()) {
            throw new PersistenceFailure(HttpStatus.CONFLICT, "REVIEW_VERSION_CONFLICT",
                    "The review changed. Reload it before submitting a new update.");
        }
        if ((update.status() == ReviewStatus.RESOLVED) != (update.resolution() != null)) {
            throw new PersistenceFailure(HttpStatus.BAD_REQUEST, "INVALID_RESOLUTION",
                    "A resolution is required when closing a case.");
        }
        if (review.status == ReviewStatus.RESOLVED
                && (update.status() != review.status || update.resolution() != review.resolution)) {
            throw new PersistenceFailure(HttpStatus.CONFLICT, "REVIEW_RESOLVED",
                    "The resolution is final. Add a note using its existing status and resolution.");
        }
        Instant now = Instant.now();
        review.status = update.status();
        review.resolution = update.resolution();
        // Hibernate increments the row version for note-only updates as well.
        review.updatedAt = now.isAfter(review.updatedAt) ? now : review.updatedAt.plus(1, ChronoUnit.MICROS);
        em.persist(new ReviewHistory(review, update.reviewer(), update.note(), review.updatedAt));
        em.flush();
        return reviewSummary(review);
    }

    private ReviewCase review(long id, LockModeType lock) {
        var review = em.find(ReviewCase.class, id, lock);
        if (review == null) {
            throw missing("REVIEW_NOT_FOUND");
        }
        return review;
    }

    private CallSummary callSummary(StoredCall call) {
        return new CallSummary(call.callId, call.agentId, Instant.ofEpochSecond(call.conversationEpoch, call.conversationNano),
                call.createdAt);
    }

    private AuditSummary auditSummary(StoredAudit audit) {
        var source = (StoredCall) org.hibernate.Hibernate.unproxy(audit.call);
        return new AuditSummary(audit.id, source.callId, source.agentId, audit.status, audit.severity,
                audit.auditMode, audit.semanticStatus, audit.policyRevision, audit.createdAt);
    }

    private ReviewSummary reviewSummary(ReviewCase review) {
        return new ReviewSummary(review.id, review.status, review.resolution, review.version, review.createdAt,
                review.updatedAt, auditSummary((StoredAudit) org.hibernate.Hibernate.unproxy(review.audit)));
    }

    private CallMetadata metadata(StoredCall call) {
        if (call.trustedEvents == null) {
            return null;
        }
        try {
            return new CallMetadata(mapper.<List<TrustedEvent>>readValue(call.trustedEvents, new TypeReference<>() {}));
        } catch (JsonProcessingException exception) {
            throw new PersistenceFailure(HttpStatus.SERVICE_UNAVAILABLE, "PERSISTENCE_UNAVAILABLE",
                    "Stored call metadata could not be read.");
        }
    }

    private PersistenceFailure missing(String code) {
        return new PersistenceFailure(HttpStatus.NOT_FOUND, code, "No matching record was found.");
    }

    private Where callFilters(Filter provided) {
        var filter = provided == null ? Filter.EMPTY : provided;
        var where = new Where();
        if (filter.q() != null && !filter.q().isBlank()) {
            where.add("(lower(c.callId) like :search escape '!' or lower(c.agentId) like :search escape '!')",
                    "search", contains(filter.q()));
        }
        where.add("c.key = :callKey", "callKey",
                filter.callId() == null ? null : ContentDigest.of(mapper, filter.callId()));
        where.add("lower(c.agentId) = :agentId", "agentId",
                filter.agentId() == null ? null : filter.agentId().toLowerCase(java.util.Locale.ROOT));
        return where;
    }

    private String contains(String term) {
        return "%" + term.toLowerCase(java.util.Locale.ROOT).replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
    }

    private Where filters(Filter filter) {
        var where = callFilters(filter);
        var audit = auditFilters(filter);
        where.conditions.addAll(audit.conditions);
        where.parameters.putAll(audit.parameters);
        return where;
    }

    private Where auditFilters(Filter provided) {
        var filter = provided == null ? Filter.EMPTY : provided;
        if (filter.from() != null && filter.to() != null && !filter.from().isBefore(filter.to())) {
            throw new PersistenceFailure(HttpStatus.BAD_REQUEST, "INVALID_DATE_RANGE", "The start must precede the end.");
        }
        var where = new Where();
        where.add("a.status = :status", "status", filter.status());
        where.add("a.severity = :severity", "severity", filter.severity());
        where.add("a.auditMode = :mode", "mode", filter.mode());
        where.add("a.createdAt >= :fromDate", "fromDate", filter.from());
        where.add("a.createdAt < :toDate", "toDate", filter.to());
        where.add("exists (select v.id from StoredFinding v where v.audit = a and v.policyId = :policy)",
                "policy", filter.policyId());
        return where;
    }

    private Where findingFilters(Filter filter) {
        var input = filter == null ? Filter.EMPTY : filter;
        var where = filters(new Filter(input.q(), input.callId(), input.agentId(), input.status(), null,
                null, input.mode(), input.from(), input.to()));
        where.add("f.policyId = :policy", "policy", input.policyId());
        where.add("f.severity = :severity", "severity", input.severity());
        return where;
    }

    private <T,R> Page<R> page(String selection, String from, String fetchFrom, Where where, String date, String id,
                               PageRequest page, Class<T> type, Function<T,R> map) {
        String direction = page.sort() == Sort.OLDEST ? " asc" : " desc";
        long total = query("select count(*)" + from + where.clause(), Long.class, where).getSingleResult();
        List<R> items = query(selection + (fetchFrom.isEmpty() ? from : fetchFrom) + where.clause()
                        + " order by " + date + direction + ", " + id + direction, type, where)
                .setFirstResult(page.page() * page.size()).setMaxResults(page.size()).getResultList().stream().map(map).toList();
        return new Page<>(page.page(), page.size(), total, items);
    }

    private <T> TypedQuery<T> query(String jpql, Class<T> type, Where where) {
        var query = em.createQuery(jpql, type);
        where.parameters.forEach(query::setParameter);
        return query;
    }

    private static class Where {
        final List<String> conditions = new ArrayList<>();
        final Map<String, Object> parameters = new LinkedHashMap<>();

        void add(String condition) {
            conditions.add(condition);
        }

        void add(String condition, String parameter, Object value) {
            if (value != null) {
                conditions.add(condition);
                parameters.put(parameter, value);
            }
        }

        String clause() {
            return conditions.isEmpty() ? "" : " where " + String.join(" and ", conditions);
        }
    }

    public enum Sort { NEWEST, OLDEST }

    public record Filter(@Size(max = 128) String q, @Size(max = 128) String callId, @Size(max = 128) String agentId,
                         AuditStatus status, Severity severity, @Size(max = 32) String policyId, AuditMode mode,
                         Instant from, Instant to) {
        static final Filter EMPTY = new Filter(null, null, null, null, null, null, null, null, null);
    }

    public record PageRequest(int page, int size, Sort sort) {
        public PageRequest {
            if (page < 0 || size < 1 || size > 100 || (long) page * size > Integer.MAX_VALUE) {
                throw new PersistenceFailure(HttpStatus.BAD_REQUEST, "INVALID_PAGE", "Use page >= 0 and size 1–100.");
            }
        }
    }

    public record Page<T>(int page, int size, long totalElements, List<T> items) {}
    public record CallSummary(String callId, String agentId, Instant conversationTimestamp, Instant createdAt) {}
    public record CallDetail(Instant createdAt, CallTranscript call) {}
    public record AuditSummary(long auditId, String callId, String agentId, AuditStatus status, Severity severity,
                               AuditMode auditMode, SemanticStatus semanticStatus, String policyRevision, Instant createdAt) {}
    public record AuditDetail(long auditId, Instant createdAt, AuditResult audit) {}
    public record Finding(long findingId, AuditSummary audit, Violation finding) {}
    public record PolicyCount(String policyId, long findings, long audits) {}
    public record DashboardSummary(long calls, long audits, Map<AuditStatus,Long> auditStatuses, long findings,
                                   long openReviews, List<AuditSummary> recentAudits) {}
    public record Trend(LocalDate date, long audits, Map<AuditStatus,Long> auditStatuses) {}
    public record ReviewSummary(long reviewId, ReviewStatus status, ReviewResolution resolution, long version,
                                Instant createdAt, Instant updatedAt, AuditSummary audit) {}
    public record ReviewDetail(ReviewSummary review, AuditResult machineAudit, Page<ReviewEntry> history) {}
    public record ReviewEntry(long id, ReviewStatus status, ReviewResolution resolution, String reviewer, String note,
                              Instant createdAt) {}
    public record ReviewUpdate(@NotNull @PositiveOrZero Long version, @NotNull ReviewStatus status,
                               ReviewResolution resolution, @NotBlank @Size(max = 128) String reviewer,
                               @NotBlank @Size(max = 2000) String note) {}
}
