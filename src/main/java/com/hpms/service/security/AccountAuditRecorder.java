package com.hpms.service.security;

import com.hpms.entity.analytics.SystemAuditLog;
import com.hpms.repository.SystemAuditLogRepository;
import com.hpms.repository.UserAccountRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.UUID;

/**
 * Audit trail for account management. {@link #record} joins the transaction of the change it describes, so a
 * change and its audit entry are saved together or not at all; {@link #recordRefusal} uses its own
 * transaction so that a refused attempt is kept although the request ends in an error.
 * Callers pass only fixed field names and non-sensitive values: never passwords or plaintext PII.
 */
@Component
public class AccountAuditRecorder {

    public static final String ENTITY_STAFF_ACCOUNT = "staff_account";
    public static final String ENTITY_PATIENT_ACCOUNT = "patient_account";

    public static final String ACTION_ADD = "ADD";
    public static final String ACTION_UPDATE = "UPDATE";
    public static final String ACTION_LOCK = "LOCK";
    public static final String ACTION_RESET_MFA = "RESET_MFA";

    private static final String OUTCOME_SUCCESS = "SUCCESS";
    private static final String OUTCOME_FAILURE = "FAILURE";

    private final SystemAuditLogRepository auditLogRepository;
    private final UserAccountRepository userAccountRepository;
    private final Clock clock;

    public AccountAuditRecorder(SystemAuditLogRepository auditLogRepository,
                                UserAccountRepository userAccountRepository,
                                Clock clock) {
        this.auditLogRepository = auditLogRepository;
        this.userAccountRepository = userAccountRepository;
        this.clock = clock;
    }

    @Transactional
    public void record(String actorId, String action, String dataEntity, String targetId, String changeDiff) {
        save(actorId, action, dataEntity, targetId, OUTCOME_SUCCESS, changeDiff);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordRefusal(String actorId, String action, String dataEntity, String targetId, String changeDiff) {
        save(actorId, action, dataEntity, targetId, OUTCOME_FAILURE, changeDiff);
    }

    private void save(String actorId, String action, String dataEntity, String targetId,
                      String outcome, String changeDiff) {
        auditLogRepository.save(SystemAuditLog.builder()
                .logId("log_" + UUID.randomUUID())
                .actor(actorId == null ? null : userAccountRepository.getReferenceById(actorId))
                .actionTimestamp(clock.instant())
                .actionType(action)
                .dataEntity(dataEntity)
                .targetId(targetId)
                .outcome(outcome)
                .changeDiff(changeDiff)
                .build());
    }
}
