package com.voiceguard.batch;

import org.springframework.http.HttpStatus;

public class BatchException extends RuntimeException {
    private final HttpStatus status;
    private final String code;

    public BatchException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public HttpStatus status() {
        return status;
    }

    public String code() {
        return code;
    }
}
