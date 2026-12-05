package com.voiceguard.persistence;

import com.voiceguard.model.AuditMode;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

interface StoredAuditRepository extends JpaRepository<StoredAudit, Long> {
    Optional<StoredAudit> findByCall_KeyAndPolicyRevisionAndAuditModeAndExecutionKey(
            String callKey, String revision, AuditMode mode, String executionKey);
}
