package com.voiceguard.controller;

import com.voiceguard.batch.AuditBatchService;
import com.voiceguard.batch.AuditBatchService.Page;
import com.voiceguard.batch.AuditBatchService.Summary;
import com.voiceguard.batch.BatchException;
import com.voiceguard.batch.BatchInput;
import com.voiceguard.model.AuditMode;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import com.voiceguard.model.CallTranscript;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.Locale;
import java.util.UUID;

@RestController
@RequestMapping("/api/audit")
public class BatchController {
    private final BatchInput input;
    private final AuditBatchService batches;

    public BatchController(BatchInput input, AuditBatchService batches) {
        this.input = input;
        this.batches = batches;
    }

    @PostMapping(path = "/batch", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.ACCEPTED)
    @Operation(summary = "Submit a JSON array of calls",
            description = "Audit the accepted calls asynchronously in the requested mode.",
            requestBody = @io.swagger.v3.oas.annotations.parameters.RequestBody(
            required = true, content = @Content(mediaType = "application/json",
            array = @ArraySchema(schema = @Schema(implementation = CallTranscript.class)))))
    public Summary batch(HttpServletRequest request, @RequestParam(defaultValue = "STANDARD") AuditMode mode,
                         @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey)
            throws IOException {
        return batches.submit(input.read(request.getInputStream(), false), mode, idempotencyKey);
    }

    @PostMapping(path = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.ACCEPTED)
    @Operation(summary = "Upload a UTF-8 JSON array or CSV file")
    public Summary upload(@RequestPart("file") MultipartFile file,
                          @RequestParam(defaultValue = "STANDARD") AuditMode mode,
                          @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey) throws IOException {
        String name = file.getOriginalFilename();
        String format = name == null ? "" : name.toLowerCase(Locale.ROOT);
        if (!format.endsWith(".json") && !format.endsWith(".csv")) {
            throw new BatchException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "UNSUPPORTED_FILE", "Upload a .json or .csv file.");
        }
        try (var source = file.getInputStream()) {
            return batches.submit(input.read(source, format.endsWith(".csv")), mode, idempotencyKey);
        }
    }

    @GetMapping("/batch/{batchId}")
    @Operation(summary = "Fetch batch status and progress")
    public Summary status(@PathVariable UUID batchId) {
        return batches.status(batchId);
    }

    @GetMapping("/batch/{batchId}/results")
    @Operation(summary = "Fetch terminal results by input position, using zero-based pages")
    public Page results(@PathVariable UUID batchId, @RequestParam(defaultValue = "0") int page,
                        @RequestParam(defaultValue = "25") int size) {
        return batches.results(batchId, page, size);
    }
}
