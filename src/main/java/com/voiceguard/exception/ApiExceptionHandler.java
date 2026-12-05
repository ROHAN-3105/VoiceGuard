package com.voiceguard.exception;

import com.voiceguard.batch.BatchException;
import com.voiceguard.exception.InvalidTranscriptException.Issue;
import com.voiceguard.persistence.PersistenceFailure;
import jakarta.persistence.PersistenceException;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

import java.util.List;

@RestControllerAdvice
public class ApiExceptionHandler {
    @ExceptionHandler(PersistenceFailure.class)
    public ResponseEntity<ErrorBody> persistenceConflict(PersistenceFailure exception) {
        return ResponseEntity.status(exception.status()).body(new ErrorBody("ERROR", exception.code(),
                List.of(new Issue("request", exception.getMessage()))));
    }

    @ExceptionHandler({DataAccessException.class, TransactionException.class, PersistenceException.class})
    @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    public ErrorBody databaseUnavailable() {
        return new ErrorBody("ERROR", "PERSISTENCE_UNAVAILABLE",
                List.of(new Issue("database", "The database could not complete this operation.")));
    }

    @ExceptionHandler(BatchException.class)
    public ResponseEntity<ErrorBody> batchError(BatchException exception) {
        return ResponseEntity.status(exception.status()).body(new ErrorBody("ERROR", exception.code(),
                List.of(new Issue("batch", exception.getMessage()))));
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    @ResponseStatus(HttpStatus.PAYLOAD_TOO_LARGE)
    public ErrorBody oversizedUpload() {
        return new ErrorBody("ERROR", "UPLOAD_TOO_LARGE",
                List.of(new Issue("file", "The multipart request exceeds the byte limit.")));
    }

    @ExceptionHandler(InvalidTranscriptException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ErrorBody invalidTranscript(InvalidTranscriptException exception) {
        return new ErrorBody("ERROR", "INVALID_TRANSCRIPT", exception.issues());
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ErrorBody unreadableRequest() {
        return new ErrorBody("ERROR", "INVALID_JSON",
                List.of(new Issue("body", "Provide JSON matching the call transcript schema.")));
    }

    public record ErrorBody(String status, String code, List<Issue> issues) {}
}
