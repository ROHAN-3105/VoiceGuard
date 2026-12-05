package com.voiceguard.evaluation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voiceguard.batch.BatchException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Comparator;
import java.util.List;

@Component
public class ReportStore {
    private final ObjectMapper mapper;
    private final Path directory;

    public ReportStore(ObjectMapper mapper, @Value("${voiceguard.reports-directory}") Path directory) {
        this.mapper = mapper;
        this.directory = directory;
    }

    public Path write(String kind, String runId, Object report) throws IOException {
        Files.createDirectories(directory);
        Path destination = directory.resolve(kind + "-" + runId + ".json");
        Path temporary = Files.createTempFile(directory, ".report-", ".tmp");
        try {
            mapper.writerWithDefaultPrettyPrinter().writeValue(temporary.toFile(), report);
            try {
                Files.move(temporary, destination, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException exception) {
                Files.move(temporary, destination);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
        return destination;
    }

    public JsonNode latest(String kind) throws IOException {
        List<Path> files = files(kind, 1);
        if (files.isEmpty()) {
            throw new BatchException(HttpStatus.NOT_FOUND, "REPORT_UNAVAILABLE", "No measured report is available.");
        }
        return mapper.readTree(files.getFirst().toFile());
    }

    public List<RecordedReport> history(String kind) throws IOException {
        var history = new java.util.ArrayList<RecordedReport>();
        for (Path file : files(kind, 25)) {
            history.add(new RecordedReport(file.getFileName().toString(), mapper.readTree(file.toFile())));
        }
        return history;
    }

    private List<Path> files(String kind, int limit) throws IOException {
        if (!Files.isDirectory(directory)) {
            return List.of();
        }
        try (var files = Files.list(directory)) {
            return files.filter(Files::isRegularFile)
                    .filter(file -> file.getFileName().toString().startsWith(kind + "-")
                            && file.getFileName().toString().endsWith(".json"))
                    .sorted(Comparator.reverseOrder()).limit(limit).toList();
        }
    }

    public record RecordedReport(String reportId, JsonNode report) {}
}
