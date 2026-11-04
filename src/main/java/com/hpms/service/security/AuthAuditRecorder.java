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
 * Writes authentication events to {@code system_audit_log}. Runs in its own transaction so that
 * failure records survive the rollback of the business transaction that raised the error.
 * Never receives passwords, OTPs, tokens or secrets.
 */
@Component
public class AuthAuditRecorder {

    public static final String ACTION_LOGIN = "LOGIN";
    public static final String ACTION_AUTO_LOCK = "AUTO_LOCK";
    public static final String ACTION_LOGOUT = "LOGOUT";
    public static final String OUTCOME_SUCCESS = "SUCCESS";
    public static final String OUTCOME_FAILURE = "FAILURE";

    public static final String ENTITY_PASSWORD = "auth.password";
    public static final String ENTITY_MFA_ENROLLMENT = "auth.mfa.enrollment";
    public static final String ENTITY_MFA_TOTP = "auth.mfa.totp";
    public static final String ENTITY_MFA_RECOVERY = "auth.mfa.recovery";
    public static final String ENTITY_REFRESH_REUSE = "auth.refresh.reuse";
    public static final String ENTITY_LOGOUT = "auth.logout";
    public static final String ENTITY_LOGOUT_ALL = "auth.logout.all";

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
