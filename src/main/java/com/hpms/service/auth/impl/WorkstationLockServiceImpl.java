package com.hpms.service.auth.impl;

import com.hpms.constant.AuditConstants;
import com.hpms.constant.AuthConstants;
import com.hpms.dto.response.auth.WorkstationLockStatusResponse;
import com.hpms.entity.auth.Session;
import com.hpms.entity.auth.UserAccount;
import com.hpms.enums.Role;
import com.hpms.exception.AppException;
import com.hpms.exception.AuthErrorCode;
import com.hpms.repository.auth.SessionRepository;
import com.hpms.service.auth.IssuedTokens;
import com.hpms.service.auth.SessionService;
import com.hpms.service.auth.WorkstationLockService;
import com.hpms.service.security.audit.AuthAuditRecorder;
import com.hpms.service.security.token.SessionTokenIssuer;
import com.hpms.service.security.workstation.WorkstationLockStore;
import com.hpms.util.SecretTokenUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;

/**
 * Coordinates temporary workstation locking, status checks, and password unlock with 5-attempt lockout (UC-AUTH-04).
 */
@Service
public class WorkstationLockServiceImpl implements WorkstationLockService {

    private static final Logger log = LoggerFactory.getLogger(WorkstationLockServiceImpl.class);

    private final SessionRepository sessionRepository;
    private final SessionService sessionService;
    private final SessionTokenIssuer tokenIssuer;
    private final WorkstationLockStore lockStore;
    private final PasswordEncoder passwordEncoder;
    private final AuthAuditRecorder audit;
    private final Clock clock;

    /** Creates the workstation lock service with session, lock store, password encoder and audit dependencies. */
    public WorkstationLockServiceImpl(SessionRepository sessionRepository,
                                      SessionService sessionService,
                                      SessionTokenIssuer tokenIssuer,
                                      WorkstationLockStore lockStore,
                                      PasswordEncoder passwordEncoder,
                                      AuthAuditRecorder audit,
                                      Clock clock) {
        this.sessionRepository = sessionRepository;
        this.sessionService = sessionService;
        this.tokenIssuer = tokenIssuer;
        this.lockStore = lockStore;
        this.passwordEncoder = passwordEncoder;
        this.audit = audit;
        this.clock = clock;
    }

    /** Locks the staff session in the workstation lock store and records an audit milestone. */
    @Override
    @Transactional(readOnly = true)
    public WorkstationLockStatusResponse lock(String userId, String sessionId, String role) {
        if (!Role.isStaffRole(role)) {
            throw new AppException(AuthErrorCode.WORKSTATION_LOCK_FORBIDDEN);
        }
        Instant now = clock.instant();
        Session session = resolveActiveSession(userId, sessionId, null, now, false);
        UserAccount user = requireActiveStaff(session.getUser());

        lockStore.lockSession(session.getId(), session.getExpiredAt());
        audit.record(user.getUserId(), AuditConstants.ACTION_LOCK,
                AuditConstants.ENTITY_WORKSTATION_LOCK, AuditConstants.OUTCOME_SUCCESS);
        log.info("Workstation locked for user ID: {}, session ID: {}", user.getUserId(), session.getId());
        return statusFor(user, session.getId());
    }

    /** Returns the workstation lock state and failed attempt count for the resolved active session. */
    @Override
    @Transactional(readOnly = true)
    public WorkstationLockStatusResponse status(String jwtUserId, String jwtSessionId, String refreshToken) {
        Instant now = clock.instant();
        Session session = resolveActiveSession(jwtUserId, jwtSessionId, refreshToken, now, false);
        UserAccount user = requireActiveStaff(session.getUser());
        return statusFor(user, session.getId());
    }

    /**
     * Unlocks a locked workstation after verifying the user's password; 5 consecutive failures revoke the session family.
     *
     * <p>{@code noRollbackFor} ensures session revocation commits even when throwing {@link AppException}.
     */
    @Override
    @Transactional(noRollbackFor = AppException.class)
    public IssuedTokens unlock(String jwtUserId, String jwtSessionId, String refreshToken, String password) {
        Instant now = clock.instant();
        Session session = resolveActiveSession(jwtUserId, jwtSessionId, refreshToken, now, true);
        UserAccount user = requireActiveStaff(session.getUser());

        if (!lockStore.isSessionLocked(session.getId())) {
            throw new AppException(AuthErrorCode.WORKSTATION_NOT_LOCKED);
        }

        if (!passwordEncoder.matches(password, user.getPasswordHash())) {
            int attempts = lockStore.recordFailedUnlockAttempt(session.getId(), AuthConstants.WORKSTATION_LOCK_TTL);
            audit.record(user.getUserId(), AuditConstants.ACTION_UPDATE,
                    AuditConstants.ENTITY_WORKSTATION_UNLOCK, AuditConstants.OUTCOME_FAILURE);
            if (attempts >= AuthConstants.MAX_WORKSTATION_UNLOCK_ATTEMPTS) {
                sessionService.revokeSessionFamily(session);
                lockStore.clearLock(session.getId());
                audit.record(user.getUserId(), AuditConstants.ACTION_AUTO_LOCK,
                        AuditConstants.ENTITY_WORKSTATION_UNLOCK, AuditConstants.OUTCOME_SUCCESS);
                log.warn("Workstation unlock failed {} times; session revoked for user ID: {}",
                        attempts, user.getUserId());
                throw new AppException(AuthErrorCode.WORKSTATION_UNLOCK_ATTEMPTS_EXCEEDED);
            }
            throw new AppException(AuthErrorCode.WORKSTATION_UNLOCK_INVALID);
        }

        lockStore.clearLock(session.getId());
        audit.record(user.getUserId(), AuditConstants.ACTION_UPDATE,
                AuditConstants.ENTITY_WORKSTATION_UNLOCK, AuditConstants.OUTCOME_SUCCESS);

        String familyId = session.getFamilyId() != null ? session.getFamilyId() : session.getId();
        session.setRotatedAt(now);
        sessionRepository.save(session);
        log.info("Workstation unlocked for user ID: {}, session ID: {}", user.getUserId(), session.getId());
        return tokenIssuer.issue(user, familyId);
    }

    /** Resolves an active, unrotated, unrevoked session from either the refresh cookie or JWT session id. */
    private Session resolveActiveSession(String jwtUserId, String jwtSessionId, String refreshToken,
                                         Instant now, boolean forUpdate) {
        if (refreshToken != null && !refreshToken.isBlank()) {
            String tokenHash = SecretTokenUtil.sha256Hex(refreshToken);
            Session byCookie = (forUpdate
                    ? sessionRepository.findByRefreshToken(tokenHash)
                    : sessionRepository.findByRefreshTokenReadOnly(tokenHash))
                    .orElseThrow(WorkstationLockServiceImpl::invalidSession);
            if (jwtUserId != null && !jwtUserId.equals(byCookie.getUser().getUserId())) {
                throw invalidSession();
            }
            if (byCookie.getRotatedAt() != null) {
                sessionService.revokeSessionFamily(byCookie);
                throw invalidSession();
            }
            if (byCookie.getRevokeAt() != null || !now.isBefore(byCookie.getExpiredAt())) {
                throw invalidSession();
            }
            return byCookie;
        }
        if (jwtSessionId == null || jwtSessionId.isBlank()) {
            throw invalidSession();
        }
        Session byId = (forUpdate
                ? sessionRepository.findByIdForUpdate(jwtSessionId)
                : sessionRepository.findById(jwtSessionId))
                .orElseThrow(WorkstationLockServiceImpl::invalidSession);
        if (jwtUserId != null && !jwtUserId.equals(byId.getUser().getUserId())) {
            throw invalidSession();
        }
        if (byId.getRotatedAt() != null || byId.getRevokeAt() != null || !now.isBefore(byId.getExpiredAt())) {
            throw invalidSession();
        }
        return byId;
    }

    /** Ensures the session owner is active and holds a hospital staff role. */
    private static UserAccount requireActiveStaff(UserAccount user) {
        if (!Boolean.TRUE.equals(user.getIsActive())) {
            throw new AppException(AuthErrorCode.ACCOUNT_DISABLED);
        }
        if (!Role.isStaffRole(user.getRole())) {
            throw new AppException(AuthErrorCode.WORKSTATION_LOCK_FORBIDDEN);
        }
        return user;
    }

    /** Builds the lock status payload with role-specific inactivity timeout. */
    private WorkstationLockStatusResponse statusFor(UserAccount user, String sessionId) {
        boolean locked = lockStore.isSessionLocked(sessionId);
        int failedAttempts = locked ? lockStore.getFailedUnlockAttempts(sessionId) : 0;
        long timeoutSeconds = Role.ADMIN.is(user.getRole())
                ? AuthConstants.WORKSTATION_ADMIN_IDLE_TIMEOUT.toSeconds()
                : AuthConstants.WORKSTATION_CLINICAL_IDLE_TIMEOUT.toSeconds();
        return new WorkstationLockStatusResponse(locked, failedAttempts,
                AuthConstants.MAX_WORKSTATION_UNLOCK_ATTEMPTS, timeoutSeconds);
    }

    /** Creates the standard invalid-session exception without leaking details. */
    private static AppException invalidSession() {
        return new AppException(AuthErrorCode.REFRESH_TOKEN_INVALID);
    }
}
