package com.voiceguard.persistence;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voiceguard.model.AuditMode;
import com.voiceguard.model.CallTranscript;
import com.voiceguard.policy.PolicyRegistry;
import com.voiceguard.semantic.SemanticAnalysisProperties;
import com.voiceguard.service.AuditService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.sql.SQLException;
import java.util.List;

@Service
public class AuditExecution {
    private final AuditService engine;
    private final AuditArchive archive;
    private final ObjectMapper mapper;
    private final PolicyRegistry policies;
    private final String hybridKey;

    public AuditExecution(AuditService engine, ObjectProvider<AuditArchive> archive, ObjectMapper mapper,
                          PolicyRegistry policies, SemanticAnalysisProperties semantic) {
        this.engine = engine;
        this.archive = archive.getIfAvailable();
        this.mapper = mapper;
        this.policies = policies;
        hybridKey = ContentDigest.of(mapper, semantic);
    }

    public AuditArchive.Saved audit(CallTranscript call, boolean acceptTrustedEvents,
                                    AuditMode mode, AuditArchive.BatchSlot slot) {
        if (archive == null) {
            return new AuditArchive.Saved(null, engine.audit(call, acceptTrustedEvents, mode));
        }
        engine.validate(call, acceptTrustedEvents);
        var identity = identity(call, mode);
        var replay = archive.replay(identity, policies.revision(), mode, slot);
        if (replay != null) {
            return replay;
        }
        // Inference, including any retry or queue wait, is outside the transactions above and below.
        var result = engine.audit(call, acceptTrustedEvents, mode);
        try {
            return archive.save(identity, call, result, slot);
        } catch (RuntimeException exception) {
            if (!duplicateKey(exception)) {
                throw exception;
            }
            // The first insert may have raced another request. Its failed transaction has rolled back.
            return archive.save(identity, call, result, slot);
        }
    }

    public BatchRequest batchRequest(List<?> entries, AuditMode mode, String key) {
        return new BatchRequest(key == null ? null : ContentDigest.of(mapper, key),
                ContentDigest.of(mapper, List.of(mode, entries)));
    }

    private AuditArchive.Identity identity(CallTranscript call, AuditMode mode) {
        var events = call.metadata() == null ? List.of() : call.metadata().trustedEvents();
        try {
            return new AuditArchive.Identity(ContentDigest.of(mapper, call.callId()), call.callId(),
                    ContentDigest.of(mapper, List.of(call.agentId(), call.timestamp(), call.transcript(), events)),
                    events.isEmpty() ? null : mapper.writeValueAsString(events),
                    mode == AuditMode.STANDARD ? "STANDARD" : hybridKey);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Unable to encode trusted events", exception);
        }
    }

    public static boolean duplicateKey(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLException sql && ("23505".equals(sql.getSQLState()) || sql.getErrorCode() == 1062)) {
                return true;
            }
        }
        return false;
    }

    public record BatchRequest(String key, String hash) {}
}
