package com.voiceguard.controller;

import com.voiceguard.persistence.AuditHistory;
import com.voiceguard.persistence.AuditHistory.*;
import com.voiceguard.persistence.ReviewStatus;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api")
@ConditionalOnProperty(name = "voiceguard.persistence.enabled", havingValue = "true")
public class HistoryController {
    private final AuditHistory history;

    public HistoryController(AuditHistory history) {
        this.history = history;
    }

    @GetMapping("/calls")
    @Operation(summary = "Search persisted calls and filter by matching audit history")
    public Page<CallSummary> calls(@ParameterObject @ModelAttribute @Valid Filter filter,
                                  @ParameterObject @ModelAttribute Paging page) {
        return history.calls(filter, page.request());
    }

    @GetMapping("/calls/{callId}")
    @Operation(summary = "Read the stored transcript in its original turn order")
    public CallDetail call(@PathVariable String callId) {
        return history.call(callId);
    }

    @GetMapping(path = "/calls/by-id", params = "callId")
    @Operation(summary = "Read an exact call ID that may contain URL path delimiters")
    public CallDetail callById(@RequestParam String callId) {
        return history.call(callId);
    }

    @GetMapping("/audits")
    @Operation(summary = "List immutable audit attempts across modes and policy revisions")
    public Page<AuditSummary> audits(@ParameterObject @ModelAttribute @Valid Filter filter,
                                    @ParameterObject @ModelAttribute Paging page) {
        return history.audits(filter, page.request());
    }

    @GetMapping("/audits/{auditId}")
    @Operation(summary = "Read a stored machine audit with exact evidence and semantic execution status")
    public AuditDetail audit(@PathVariable long auditId) {
        return history.audit(auditId);
    }

    @GetMapping("/violations")
    @Operation(summary = "List individual confirmed and uncertain findings")
    public Page<Finding> violations(@ParameterObject @ModelAttribute @Valid Filter filter,
                                    @ParameterObject @ModelAttribute Paging page) {
        return history.findings(filter, page.request());
    }

    @GetMapping("/dashboard/summary")
    @Operation(summary = "Aggregate persisted outcomes and include recent audits")
    public DashboardSummary summary(@ParameterObject @ModelAttribute @Valid Filter filter) {
        return history.dashboard(filter);
    }

    @GetMapping("/dashboard/trends")
    @Operation(summary = "Count persisted audits by UTC day and status, including days with no activity")
    public List<Trend> trends(@ParameterObject @ModelAttribute @Valid Filter filter) {
        return history.trends(filter);
    }

    @GetMapping("/dashboard/policies")
    @Operation(summary = "Group persisted findings by policy ID")
    public List<PolicyCount> policies(@ParameterObject @ModelAttribute @Valid Filter filter) {
        return history.policies(filter);
    }

    @GetMapping("/reviews")
    @Operation(summary = "List human review cases")
    public Page<ReviewSummary> reviews(@ParameterObject @ModelAttribute @Valid Filter filter,
                                       @RequestParam(required = false) ReviewStatus reviewStatus,
                                       @ParameterObject @ModelAttribute Paging page) {
        return history.reviews(filter, reviewStatus, page.request());
    }

    @GetMapping("/reviews/{reviewId}")
    @Operation(summary = "Read a review, its immutable machine audit, and its latest history")
    public ReviewDetail review(@PathVariable long reviewId) {
        return history.review(reviewId);
    }

    @GetMapping("/reviews/{reviewId}/history")
    @Operation(summary = "Page through the append-only review history")
    public Page<ReviewEntry> reviewHistory(@PathVariable long reviewId, @ParameterObject @ModelAttribute Paging page) {
        return history.history(reviewId, page.request());
    }

    @PatchMapping("/reviews/{reviewId}")
    @Operation(summary = "Add a reviewer note or resolve a case",
            description = "Send the current version. A stale version returns HTTP 409. The machine audit remains immutable.")
    public ReviewSummary updateReview(@PathVariable long reviewId, @Valid @RequestBody ReviewUpdate update) {
        return history.updateReview(reviewId, update);
    }

    public record Paging(Integer page, Integer size, Sort sort) {
        PageRequest request() {
            return new PageRequest(page == null ? 0 : page, size == null ? 25 : size, sort);
        }
    }
}
