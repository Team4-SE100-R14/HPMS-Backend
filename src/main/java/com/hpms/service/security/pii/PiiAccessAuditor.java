package com.hpms.service.security.pii;

import com.hpms.entity.analytics.SystemAuditLog;
import com.hpms.repository.SystemAuditLogRepository;
import com.hpms.repository.UserAccountRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.UUID;

/**
 * Records every attempt to reveal masked PII in {@code system_audit_log} (REQ-ADM-06 / SEC-AUDIT-01).
 * Runs in its own transaction so a failed attempt is kept even when the request's transaction rolls
 * back. Receives only the field name and a fixed reason code, never a value.
 */
@Component
public class PiiAccessAuditor {

    public static final String ACTION_UNMASK = "UNMASK";
    public static final String ENTITY_PATIENT = "patient";
    public static final String OUTCOME_SUCCESS = "SUCCESS";
    public static final String OUTCOME_FAILURE = "FAILURE";

    /** Why an attempt failed; fixed values so the audit trail stays searchable and free of free text. */
    public enum FailureReason {
        NOT_AUTHORIZED, PATIENT_NOT_FOUND, VALUE_NOT_SET, DECRYPTION_FAILED
    }

    private static final int MAX_TARGET_ID_LENGTH = 50;

    private final SystemAuditLogRepository auditLogRepository;
    private final UserAccountRepository userAccountRepository;
    private final Clock clock;

    public PiiAccessAuditor(SystemAuditLogRepository auditLogRepository,
                            UserAccountRepository userAccountRepository,
                            Clock clock) {
        this.auditLogRepository = auditLogRepository;
        this.userAccountRepository = userAccountRepository;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordSuccess(String actorId, String patientId, PiiField attribute) {
        save(actorId, patientId, OUTCOME_SUCCESS, "{\"attribute\":\"" + attribute.name() + "\"}");
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordFailure(String actorId, String patientId, PiiField attribute, FailureReason reason) {
        save(actorId, patientId, OUTCOME_FAILURE,
                "{\"attribute\":\"" + attribute.name() + "\",\"reason\":\"" + reason.name() + "\"}");
    }

    private void save(String actorId, String patientId, String outcome, String changeDiff) {
        auditLogRepository.save(SystemAuditLog.builder()
                .logId("log_" + UUID.randomUUID())
                .actor(actorId == null ? null : userAccountRepository.getReferenceById(actorId))
                .actionTimestamp(clock.instant())
                .actionType(ACTION_UNMASK)
                .dataEntity(ENTITY_PATIENT)
                // The id comes from the URL, so an oversized one is left out rather than failing the insert.
                .targetId(patientId != null && patientId.length() <= MAX_TARGET_ID_LENGTH ? patientId : null)
                .outcome(outcome)
                .changeDiff(changeDiff)
                .build());
    }
}
