package com.hpms.service.security.pii;

import com.hpms.constant.AuditConstants;
import com.hpms.constant.PiiConstants;
import com.hpms.entity.analytics.SystemAuditLog;
import com.hpms.enums.PiiAccessFailureReason;
import com.hpms.enums.PiiField;
import com.hpms.repository.analytics.SystemAuditLogRepository;
import com.hpms.repository.auth.UserAccountRepository;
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
        save(actorId, patientId, AuditConstants.OUTCOME_SUCCESS, "{\"attribute\":\"" + attribute.name() + "\"}");
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordFailure(String actorId, String patientId, PiiField attribute, PiiAccessFailureReason reason) {
        save(actorId, patientId, AuditConstants.OUTCOME_FAILURE,
                "{\"attribute\":\"" + attribute.name() + "\",\"reason\":\"" + reason.name() + "\"}");
    }

    private void save(String actorId, String patientId, String outcome, String changeDiff) {
        auditLogRepository.save(SystemAuditLog.builder()
                .logId("log_" + UUID.randomUUID())
                .actor(actorId == null ? null : userAccountRepository.getReferenceById(actorId))
                .actionTimestamp(clock.instant())
                .actionType(AuditConstants.ACTION_UNMASK)
                .dataEntity(AuditConstants.ENTITY_PATIENT)
                // The id comes from the URL, so an oversized one is left out rather than failing the insert.
                .targetId(patientId != null && patientId.length() <= PiiConstants.MAX_AUDIT_TARGET_ID_LENGTH ? patientId : null)
                .outcome(outcome)
                .changeDiff(changeDiff)
                .build());
    }
}
