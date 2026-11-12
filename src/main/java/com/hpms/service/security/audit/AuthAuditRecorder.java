package com.hpms.service.security.audit;

import com.hpms.entity.analytics.SystemAuditLog;
import com.hpms.repository.analytics.SystemAuditLogRepository;
import com.hpms.repository.auth.UserAccountRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.UUID;

/**
 * Writes authentication events to {@code system_audit_log}. Runs in its own transaction so that
 * failure records survive the rollback of the business transaction that raised the error.
 * Never receives passwords, OTPs, tokens or secrets.
 */
@Component
public class AuthAuditRecorder {

    private final SystemAuditLogRepository auditLogRepository;
    private final UserAccountRepository userAccountRepository;
    private final Clock clock;

    public AuthAuditRecorder(SystemAuditLogRepository auditLogRepository,
                             UserAccountRepository userAccountRepository,
                             Clock clock) {
        this.auditLogRepository = auditLogRepository;
        this.userAccountRepository = userAccountRepository;
        this.clock = clock;
    }

    /**
     * @param actorId user the event belongs to; {@code null} when the username did not match any account
     * @param method  which authentication step/method the event describes (stored in {@code data_entity})
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void record(String actorId, String actionType, String method, String outcome) {
        SystemAuditLog entry = SystemAuditLog.builder()
                .logId("log_" + UUID.randomUUID())
                .actor(actorId == null ? null : userAccountRepository.getReferenceById(actorId))
                .actionTimestamp(clock.instant())
                .actionType(actionType)
                .dataEntity(method)
                .targetId(actorId)
                .outcome(outcome)
                .build();
        auditLogRepository.save(entry);
    }
}
