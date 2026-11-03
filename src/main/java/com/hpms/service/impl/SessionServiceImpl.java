package com.hpms.service.impl;

import com.hpms.entity.auth.Session;
import com.hpms.entity.auth.UserAccount;
import com.hpms.exception.AppException;
import com.hpms.exception.AuthErrorCode;
import com.hpms.repository.SessionRepository;
import com.hpms.service.IssuedTokens;
import com.hpms.service.SessionService;
import com.hpms.service.security.AuthAuditRecorder;
import com.hpms.service.security.SessionTokenIssuer;
import com.hpms.service.security.TokenRevocationStore;
import com.hpms.util.AuthConstants;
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
        if (refreshToken == null || refreshToken.isBlank()) {
            throw invalid();
        }

        Session session = sessionRepository.findByRefreshToken(SecretTokenUtil.sha256Hex(refreshToken))
                .orElseThrow(SessionServiceImpl::invalid);
        Instant now = clock.instant();

        if (session.getRotatedAt() != null) {
            revokeFamily(session, now);
            throw invalid();
        }
        if (session.getRevokeAt() != null || !now.isBefore(session.getExpiredAt())) {
            throw invalid();
        }

        UserAccount user = session.getUser();
        if (!Boolean.TRUE.equals(user.getIsActive())) {
            throw new AppException(AuthErrorCode.ACCOUNT_DISABLED);
        }

        String familyId = familyOf(session);
        session.setFamilyId(familyId);
        session.setRotatedAt(now);
        sessionRepository.save(session);

        return tokenIssuer.issue(user, familyId);
    }

    /**
     * Reuse of a rotated refresh token: either the thief or the legitimate client holds a dead
     * token, and there is no way to tell which, so every session of the family is ended.
     */
    private void revokeFamily(Session reused, Instant now) {
        String familyId = familyOf(reused);
        List<Session> family = new ArrayList<>(sessionRepository.findByFamilyId(familyId));
        if (family.stream().noneMatch(s -> s.getId().equals(reused.getId()))) {
            family.add(reused);
        }

        Instant accessTokensExpireAt = now.plus(AuthConstants.ACCESS_TOKEN_TTL);
        for (Session member : family) {
            if (member.getRevokeAt() == null) {
                member.setRevokeAt(now);
            }
            revocationStore.revokeSession(member.getId(), accessTokensExpireAt);
        }
        sessionRepository.saveAll(family);

        String userId = reused.getUser().getUserId();
        audit.record(userId, AuthAuditRecorder.ACTION_LOGOUT, AuthAuditRecorder.ENTITY_REFRESH_REUSE,
                AuthAuditRecorder.OUTCOME_FAILURE);
        log.warn("Refresh token reuse detected, revoked {} session(s) of the family for user ID: {}",
                family.size(), userId);
    }

    private static String familyOf(Session session) {
        return session.getFamilyId() != null ? session.getFamilyId() : session.getId();
    }

    private static AppException invalid() {
        return new AppException(AuthErrorCode.REFRESH_TOKEN_INVALID);
    }
}
