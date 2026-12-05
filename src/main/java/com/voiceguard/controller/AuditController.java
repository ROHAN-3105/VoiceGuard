package com.voiceguard.controller;

import com.voiceguard.model.AuditMode;
import com.voiceguard.model.AuditResult;
import com.voiceguard.model.AuditStatus;
import com.voiceguard.model.CallTranscript;
import com.voiceguard.model.SafetyPolicy;
import com.voiceguard.persistence.AuditExecution;
import com.voiceguard.policy.PolicyRegistry;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping(path = "/api", produces = MediaType.APPLICATION_JSON_VALUE)
public class AuditController {
    private final PolicyRegistry registry;
    private final AuditExecution execution;
    private final boolean acceptTrustedEvents;

    public AuditController(PolicyRegistry registry, AuditExecution execution,
                           @Value("${voiceguard.accept-trusted-events}") boolean acceptTrustedEvents) {
        this.registry = registry;
        this.execution = execution;
        this.acceptTrustedEvents = acceptTrustedEvents;
    }

    @GetMapping("/health")
    public Map<String, String> health() {
        return Map.of("status", "UP");
    }

    @GetMapping("/policies")
    public PolicyResponse policies() {
        return new PolicyResponse(registry.revision(), registry.policies());
    }

    @PostMapping(path = "/audit/call", consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Audit one call", description = "HYBRID adds selected local semantic analysis. "
            + "Check semanticStatus for incomplete analysis, including in Java-confirmed violations.")
    @ApiResponse(responseCode = "200", description = "Audit outcome",
            headers = @Header(name = "X-Audit-Id", description = "ID of the persisted machine audit, when storage is enabled"))
    @ApiResponse(responseCode = "409", description = "Call ID is already assigned to different conversation content")
    @ApiResponse(responseCode = "503", description = "The database could not complete the operation")
    public ResponseEntity<AuditResult> audit(@RequestBody CallTranscript transcript,
            @Parameter(description = "Requested audit mode") @RequestParam(defaultValue = "STANDARD") AuditMode mode) {
        var saved = execution.audit(transcript, acceptTrustedEvents, mode, null);
        var response = ResponseEntity.status(saved.result().status() == AuditStatus.ERROR
                ? HttpStatus.INTERNAL_SERVER_ERROR : HttpStatus.OK);
        if (saved.auditId() != null) {
            response.header("X-Audit-Id", saved.auditId().toString());
        }
        return response.body(saved.result());
    }

    public record PolicyResponse(String policyRevision, List<SafetyPolicy> policies) {}
}
