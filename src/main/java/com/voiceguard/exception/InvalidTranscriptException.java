package com.voiceguard.exception;

import java.util.List;

public class InvalidTranscriptException extends RuntimeException {
    private final List<Issue> issues;

    public InvalidTranscriptException(List<Issue> issues) {
        super("Invalid transcript");
        this.issues = List.copyOf(issues);
    }

    public List<Issue> issues() {
        return issues;
    }

    public record Issue(String field, String message) {}
}
