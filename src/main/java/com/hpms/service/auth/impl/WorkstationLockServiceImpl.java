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
import com.hpms.service.security.workstation.WorkstationLockGuard;
import com.hpms.service.security.workstation.WorkstationLockedEvent;
import com.hpms.util.SecretTokenUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Locks and unlocks a staff workstation. The lock and the count of wrong passwords are kept on the session row;
 * Redis only caches the lock state for the request filter.
 */
@Service
public class WorkstationLockServiceImpl implements WorkstationLockService {

    private static final Logger log = LoggerFactory.getLogger(WorkstationLockServiceImpl.class);

    private final SessionRepository sessionRepository;
    private final SessionService sessionService;
    private final SessionTokenIssuer tokenIssuer;
    private final WorkstationLockGuard lockGuard;
    private final PasswordEncoder passwordEncoder;
    private final AuthAuditRecorder audit;
    private final ApplicationEventPublisher events;
    private final Clock clock;
    private final TransactionTemplate transaction;

    /** Creates the service with its session, token, password and audit collaborators. */
    public WorkstationLockServiceImpl(SessionRepository sessionRepository,
                                      SessionService sessionService,
                                      SessionTokenIssuer tokenIssuer,
                                      WorkstationLockGuard lockGuard,
                                      PasswordEncoder passwordEncoder,
                                      AuthAuditRecorder audit,
                                      ApplicationEventPublisher events,
                                      Clock clock,
                                      PlatformTransactionManager transactionManager) {
        this.sessionRepository = sessionRepository;
        this.sessionService = sessionService;
        this.tokenIssuer = tokenIssuer;
        this.lockGuard = lockGuard;
        this.passwordEncoder = passwordEncoder;
        this.audit = audit;
        this.events = events;
        this.clock = clock;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    /**
     * Locks the caller's session, resets the wrong-password count and closes its open streams. When another request
     * changed the session meanwhile, the lock is tried again on the new state: the screen must not stay open because
     * of it. Each try runs in its own transaction.
     */
    @Override
    public WorkstationLockStatusResponse lock(String userId, String sessionId, String role) {
        if (!Role.isStaffRole(role)) {
            throw new AppException(AuthErrorCode.WORKSTATION_LOCK_FORBIDDEN);
        }
        for (int attempt = 1; ; attempt++) {
            try {
                return transaction.execute(status -> lockInTransaction(userId, sessionId));
            } catch (OptimisticLockingFailureException conflict) {
                if (attempt == AuthConstants.WORKSTATION_LOCK_MAX_TRIES) {
                    throw conflict;
                }
            }
        }
    }

    /** One try of the workstation lock. */
    private WorkstationLockStatusResponse lockInTransaction(String userId, String sessionId) {
        Session session = findActiveSession(userId, sessionId, null, true);
        UserAccount user = requireActiveStaff(session.getUser());
        if (!session.isWorkstationLocked()) {
            session.setWorkstationLockedAt(clock.instant());
            session.setUnlockFailedAttempts(0);
            sessionRepository.save(session);
        }
        List<String> sessionIds = findSessionIdsWithLiveTokens(session);
        lockGuard.rememberAfterCommit(sessionIds, true);
        events.publishEvent(new WorkstationLockedEvent(sessionIds));
        audit.record(user.getUserId(), AuditConstants.ACTION_LOCK,
                AuditConstants.ENTITY_WORKSTATION_LOCK, AuditConstants.OUTCOME_SUCCESS);
        log.info("Workstation locked for user ID: {}, session ID: {}", user.getUserId(), session.getId());
        return statusOf(user, session);
    }

    /** Reads the lock state of the caller's session from the database. */
    @Override
    @Transactional(readOnly = true)
    public WorkstationLockStatusResponse status(String jwtUserId, String jwtSessionId, String refreshToken) {
        Session session = findActiveSession(jwtUserId, jwtSessionId, refreshToken, false);
        return statusOf(requireActiveStaff(session.getUser()), session);
    }

    /**
     * Checks the password: a right one unlocks and rotates the tokens, the fifth wrong one in a row ends the session.
     * {@code noRollbackFor} keeps the wrong-password count and the revocation when the request ends in an error.
     * Of several requests that read the same state, only one is answered; the others end in the same version conflict
     * whether their password was right or wrong, so guessing in parallel reveals nothing that was not counted.
     */
    @Override
    @Transactional(noRollbackFor = AppException.class)
    public IssuedTokens unlock(String jwtUserId, String jwtSessionId, String refreshToken, String password) {
        Session session = findActiveSession(jwtUserId, jwtSessionId, refreshToken, true);
        UserAccount user = requireActiveStaff(session.getUser());
        if (!session.isWorkstationLocked()) {
            throw new AppException(AuthErrorCode.WORKSTATION_NOT_LOCKED);
        }
        if (!passwordEncoder.matches(password, user.getPasswordHash())) {
            throw rejectWrongPassword(session, user);
        }
        Instant now = clock.instant();
        session.setWorkstationLockedAt(null);
        session.setUnlockFailedAttempts(0);
        session.setRotatedAt(now);
        sessionRepository.save(session);
        lockGuard.rememberAfterCommit(findSessionIdsWithLiveTokens(session), false);
        audit.record(user.getUserId(), AuditConstants.ACTION_UPDATE,
                AuditConstants.ENTITY_WORKSTATION_UNLOCK, AuditConstants.OUTCOME_SUCCESS);
        log.info("Workstation unlocked for user ID: {}, session ID: {}", user.getUserId(), session.getId());
        return tokenIssuer.issue(user, session.familyIdOrOwnId());
    }

    /**
     * Finds the sessions of the same login whose access tokens may still be accepted: the current one and those
     * rotated less than a token lifetime ago, plus the clock skew the token check allows.
     */
    private List<String> findSessionIdsWithLiveTokens(Session session) {
        Instant rotatedAfter = clock.instant()
                .minus(AuthConstants.ACCESS_TOKEN_TTL)
                .minus(AuthConstants.ACCESS_TOKEN_CLOCK_SKEW);
        return sessionRepository.findRecentSessionIdsOfFamily(session.familyIdOrOwnId(), rotatedAfter);
    }

    /** Counts a wrong password and ends the session once the limit is reached. */
    private AppException rejectWrongPassword(Session session, UserAccount user) {
        int attempts = session.getUnlockFailedAttempts() + 1;
        session.setUnlockFailedAttempts(attempts);
        sessionRepository.save(session);
        audit.record(user.getUserId(), AuditConstants.ACTION_UPDATE,
                AuditConstants.ENTITY_WORKSTATION_UNLOCK, AuditConstants.OUTCOME_FAILURE);
        if (attempts < AuthConstants.MAX_WORKSTATION_UNLOCK_ATTEMPTS) {
            return new AppException(AuthErrorCode.WORKSTATION_UNLOCK_INVALID);
        }
        sessionService.revokeSessionFamily(session);
        audit.record(user.getUserId(), AuditConstants.ACTION_AUTO_LOCK,
                AuditConstants.ENTITY_WORKSTATION_UNLOCK, AuditConstants.OUTCOME_SUCCESS);
        log.warn("Workstation unlock failed {} times; session revoked for user ID: {}", attempts, user.getUserId());
        return new AppException(AuthErrorCode.WORKSTATION_UNLOCK_ATTEMPTS_EXCEEDED);
    }

    /** Finds the live session from the refresh cookie, or from the token's session id when there is no cookie. */
    private Session findActiveSession(String jwtUserId, String jwtSessionId, String refreshToken, boolean forUpdate) {
        Session session = refreshToken != null && !refreshToken.isBlank()
                ? findByRefreshToken(refreshToken, forUpdate)
                : findBySessionId(jwtSessionId);
        if (jwtUserId != null && !jwtUserId.equals(session.getUser().getUserId())) {
            throw invalidSession();
        }
        if (session.getRotatedAt() != null) {
            // a rotated refresh cookie presented again is reuse: end the whole family
            if (forUpdate && refreshToken != null && !refreshToken.isBlank()) {
                sessionService.revokeSessionFamily(session);
            }
            throw invalidSession();
        }
        if (session.getRevokeAt() != null || !clock.instant().isBefore(session.getExpiredAt())) {
            throw invalidSession();
        }
        return session;
    }

    /** Loads the session that owns a refresh token. */
    private Session findByRefreshToken(String refreshToken, boolean forUpdate) {
        String tokenHash = SecretTokenUtil.sha256Hex(refreshToken);
        Optional<Session> found = forUpdate
                ? sessionRepository.findByRefreshToken(tokenHash)
                : sessionRepository.findByRefreshTokenReadOnly(tokenHash);
        return found.orElseThrow(WorkstationLockServiceImpl::invalidSession);
    }

    /** Loads a session by the id carried in the access token. */
    private Session findBySessionId(String sessionId) {
        if (sessionId == null || sessionId.isBlank()) {
            throw invalidSession();
        }
        return sessionRepository.findById(sessionId).orElseThrow(WorkstationLockServiceImpl::invalidSession);
    }

    /** Requires an active account with a hospital staff role. */
    private static UserAccount requireActiveStaff(UserAccount user) {
        if (!Boolean.TRUE.equals(user.getIsActive())) {
            throw new AppException(AuthErrorCode.ACCOUNT_DISABLED);
        }
        if (!Role.isStaffRole(user.getRole())) {
            throw new AppException(AuthErrorCode.WORKSTATION_LOCK_FORBIDDEN);
        }
        return user;
    }

    /** Builds the status answer with the idle timeout of the user's role. */
    private static WorkstationLockStatusResponse statusOf(UserAccount user, Session session) {
        boolean locked = session.isWorkstationLocked();
        long timeoutSeconds = Role.ADMIN.is(user.getRole())
                ? AuthConstants.WORKSTATION_ADMIN_IDLE_TIMEOUT.toSeconds()
                : AuthConstants.WORKSTATION_CLINICAL_IDLE_TIMEOUT.toSeconds();
        return new WorkstationLockStatusResponse(locked, locked ? session.getUnlockFailedAttempts() : 0,
                AuthConstants.MAX_WORKSTATION_UNLOCK_ATTEMPTS, timeoutSeconds);
    }

    /** Same answer for every invalid session, so the caller learns nothing about it. */
    private static AppException invalidSession() {
        return new AppException(AuthErrorCode.REFRESH_TOKEN_INVALID);
    }
}
