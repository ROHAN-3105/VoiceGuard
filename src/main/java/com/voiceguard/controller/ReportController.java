package com.voiceguard.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.voiceguard.evaluation.ReportStore;
import io.swagger.v3.oas.annotations.Operation;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.util.List;

@RestController
public class ReportController {
    private final ReportStore reports;

    public ReportController(ReportStore reports) {
        this.reports = reports;
    }

    @GetMapping("/api/benchmarks/latest")
    @Operation(summary = "Read the latest measured benchmark report")
    public JsonNode benchmark() throws IOException {
        return reports.latest("performance");
    }

    @GetMapping("/api/benchmarks")
    @Operation(summary = "List up to 25 recorded benchmark reports, newest first")
    public List<ReportStore.RecordedReport> history() throws IOException {
        return reports.history("performance");
    }

    @GetMapping("/api/evaluation/latest")
    @Operation(summary = "Read the latest measured accuracy evaluation")
    public JsonNode evaluation() throws IOException {
        return reports.latest("accuracy");
    }

    @GetMapping("/api/invariants/status")
    @Operation(summary = "Read the runtime invariant outcome from the latest standalone run")
    public JsonNode invariants() throws IOException {
        return reports.latest("invariants");
    }
}
