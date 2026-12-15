package com.hpms.service.auth.impl;

import com.hpms.constant.AuditConstants;
import com.hpms.constant.AuthConstants;
import com.hpms.entity.auth.Session;
import com.hpms.entity.auth.UserAccount;
import com.hpms.exception.AppException;
import com.hpms.exception.AuthErrorCode;
import com.hpms.repository.auth.SessionRepository;
import com.hpms.service.auth.IssuedTokens;
import com.hpms.service.auth.SessionService;
import com.hpms.service.security.audit.AuthAuditRecorder;
import com.hpms.service.security.token.SessionTokenIssuer;
import com.hpms.service.security.token.TokenRevocationStore;
import com.hpms.util.SecretTokenUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Service
public class SessionServiceImpl implements SessionService {

    private static final Logger log = LoggerFactory.getLogger(SessionServiceImpl.class);

    private final SessionRepository sessionRepository;
    private final SessionTokenIssuer tokenIssuer;
    private final TokenRevocationStore revocationStore;
    private final AuthAuditRecorder audit;
    private final Clock clock;

    /** Creates the session service with its token and revocation dependencies. */
    public SessionServiceImpl(SessionRepository sessionRepository,
                              SessionTokenIssuer tokenIssuer,
                              TokenRevocationStore revocationStore,
                              AuthAuditRecorder audit,
                              Clock clock) {
        this.sessionRepository = sessionRepository;
        this.tokenIssuer = tokenIssuer;
        this.revocationStore = revocationStore;
        this.audit = audit;
        this.clock = clock;
    }

    /**
     * {@code noRollbackFor} is essential: the family revocation done before a reuse is rejected
     * must be committed even though the request ends in an exception.
     */
    @Override
    @Transactional(noRollbackFor = AppException.class)
    public IssuedTokens refresh(String refreshToken) {
        Instant now = clock.instant();
        Session session = findLiveSession(refreshToken, now);
        // read from the locked row, so a Redis outage cannot let a locked workstation refresh
        if (session.isWorkstationLocked()) {
            throw new AppException(AuthErrorCode.WORKSTATION_LOCKED);
        }

        UserAccount user = session.getUser();
        if (!Boolean.TRUE.equals(user.getIsActive())) {
            throw new AppException(AuthErrorCode.ACCOUNT_DISABLED);
        }

        String familyId = session.familyIdOrOwnId();
        session.setFamilyId(familyId);
        session.setRotatedAt(now);
        sessionRepository.save(session);

        return tokenIssuer.issue(user, familyId);
    }

    @Override
    @Transactional
    public void logout(String userId, String sessionId, boolean allDevices) {
        Instant now = clock.instant();

        List<Session> targets;
        if (allDevices) {
            targets = sessionRepository.findByUser_UserIdAndRevokeAtIsNullAndExpiredAtAfter(userId, now);
        } else {
            // One device = one token family: every refresh since login created a new row in it.
            targets = sessionRepository.findById(sessionId)
                    .filter(session -> session.getUser().getUserId().equals(userId))
                    .map(this::familyMembers)
                    .orElseGet(List::of);
        }
        revokeSessions(targets, now);
        // Covers the presented token even when its row is already gone.
        revocationStore.revokeSession(sessionId, now.plus(AuthConstants.ACCESS_TOKEN_TTL));

        audit.record(userId, AuditConstants.ACTION_LOGOUT,
                allDevices ? AuditConstants.ENTITY_LOGOUT_ALL : AuditConstants.ENTITY_LOGOUT,
                AuditConstants.OUTCOME_SUCCESS);
        log.info("Logout for user ID: {}, ended {} session(s), all devices: {}", userId, targets.size(), allDevices);
    }

    /** {@code noRollbackFor} keeps the family revocation when a reused refresh token is rejected. */
    @Override
    @Transactional(noRollbackFor = AppException.class)
    public void logoutByRefreshToken(String refreshToken, boolean allDevices) {
        Session session = findLiveSession(refreshToken, clock.instant());
        logout(session.getUser().getUserId(), session.getId(), allDevices);
    }

    @Override
    @Transactional
    public void endAllSessions(String userId) {
        Instant now = clock.instant();
        List<Session> active = sessionRepository.findByUser_UserIdAndRevokeAtIsNullAndExpiredAtAfter(userId, now);
        revokeSessions(active, now);
        log.info("Ended {} active session(s) of user ID: {}", active.size(), userId);
    }

    /** Finds the usable session of a refresh token; a token that was already rotated ends its whole family. */
    private Session findLiveSession(String refreshToken, Instant now) {
        if (refreshToken == null || refreshToken.isBlank()) {
            throw invalid();
        }
        Session session = sessionRepository.findByRefreshToken(SecretTokenUtil.sha256Hex(refreshToken))
                .orElseThrow(SessionServiceImpl::invalid);
        if (session.getRotatedAt() != null) {
            revokeFamily(session, now);
            throw invalid();
        }
        if (session.getRevokeAt() != null || !now.isBefore(session.getExpiredAt())) {
            throw invalid();
        }
        return session;
    }

    /**
     * Reuse of a rotated refresh token: either the thief or the legitimate client holds a dead
     * token, and there is no way to tell which, so every session of the family is ended.
     */
    private void revokeFamily(Session reused, Instant now) {
        List<Session> family = familyMembers(reused);
        revokeSessions(family, now);

        String userId = reused.getUser().getUserId();
        audit.record(userId, AuditConstants.ACTION_LOGOUT, AuditConstants.ENTITY_REFRESH_REUSE,
                AuditConstants.OUTCOME_FAILURE);
        log.warn("Refresh token reuse detected, revoked {} session(s) of the family for user ID: {}",
                family.size(), userId);
    }

    /** The session plus every other row of its family (legacy rows without a family stand alone). */
    private List<Session> familyMembers(Session session) {
        List<Session> family = new ArrayList<>(sessionRepository.findByFamilyId(session.familyIdOrOwnId()));
        if (family.stream().noneMatch(member -> member.getId().equals(session.getId()))) {
            family.add(session);
        }
        return family;
    }

    /** Revokes every session belonging to the same token family as {@code session}. */
    @Override
    @Transactional
    public void revokeSessionFamily(Session session) {
        revokeSessions(familyMembers(session), clock.instant());
    }

    /** Ends the refresh tokens in the database and blocks the access tokens that point at them. */
    private void revokeSessions(List<Session> sessions, Instant now) {
        Instant accessTokensExpireAt = now.plus(AuthConstants.ACCESS_TOKEN_TTL);
        for (Session session : sessions) {
            if (session.getRevokeAt() == null) {
                session.setRevokeAt(now);
            }
            // an ended session has nothing left to unlock
            session.setWorkstationLockedAt(null);
            session.setUnlockFailedAttempts(0);
            revocationStore.revokeSession(session.getId(), accessTokensExpireAt);
        }
        sessionRepository.saveAll(sessions);
    }

    private static AppException invalid() {
        return new AppException(AuthErrorCode.REFRESH_TOKEN_INVALID);
    }
}
