package com.hpms.service.impl;

import com.hpms.dto.response.AuthTokenResponse;
import com.hpms.entity.auth.Session;
import com.hpms.entity.auth.UserAccount;
import com.hpms.exception.AppException;
import com.hpms.repository.SessionRepository;
import com.hpms.service.IssuedTokens;
import com.hpms.service.security.AuthAuditRecorder;
import com.hpms.service.security.SessionTokenIssuer;
import com.hpms.service.security.TokenRevocationStore;
import com.hpms.support.MutableClock;
import com.hpms.util.AuthConstants;
import com.hpms.util.SecretTokenUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class SessionServiceImplTest {

    private static final String RAW_TOKEN = "raw-refresh-token";

    @Mock private SessionRepository sessionRepository;
    @Mock private SessionTokenIssuer tokenIssuer;
    @Mock private TokenRevocationStore revocationStore;
    @Mock private AuthAuditRecorder audit;

    private MutableClock clock;
    private SessionServiceImpl service;
    private UserAccount user;
    private IssuedTokens issued;

    @BeforeEach
    void setUp() {
        clock = new MutableClock(Instant.parse("2026-11-03T08:00:00Z"));
        service = new SessionServiceImpl(sessionRepository, tokenIssuer, revocationStore, audit, clock);
        user = UserAccount.builder().userId("usr_1").username("someone").passwordHash("x")
                .role("DOCTOR").isActive(true).build();
        issued = new IssuedTokens(new AuthTokenResponse("access", "Bearer", 900, "DOCTOR", null),
                "new-refresh", AuthConstants.REFRESH_TOKEN_TTL);
        when(tokenIssuer.issue(any(), any())).thenReturn(issued);
    }

    private Session session(String id, String familyId) {
        return Session.builder().id(id).user(user).refreshToken(SecretTokenUtil.sha256Hex(RAW_TOKEN))
                .createdAt(clock.instant().minus(Duration.ofHours(1)))
                .expiredAt(clock.instant().plus(Duration.ofDays(1)))
                .familyId(familyId).build();
    }

    private void stored(Session session) {
        when(sessionRepository.findByRefreshToken(SecretTokenUtil.sha256Hex(RAW_TOKEN)))
                .thenReturn(Optional.of(session));
    }

    private static void assertInvalid(Runnable call, String code) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(AppException.class,
                e -> assertThat(e.getCode()).isEqualTo(code));
    }

    @Test
    @DisplayName("Should rotate the session and issue new tokens in the same family")
    void rotatesWithinTheFamily() {
        Session current = session("ses_2", "ses_1");
        stored(current);

        IssuedTokens result = service.refresh(RAW_TOKEN);

        assertThat(result).isSameAs(issued);
        assertThat(current.getRotatedAt()).isEqualTo(clock.instant());
        assertThat(current.getRevokeAt()).isNull();
        verify(sessionRepository).save(current);
        verify(tokenIssuer).issue(user, "ses_1");
        verifyNoInteractions(revocationStore);
    }

    @Test
    @DisplayName("Should treat a legacy session without a family as its own family")
    void legacySessionIsItsOwnFamily() {
        Session legacy = session("ses_legacy", null);
        stored(legacy);

        service.refresh(RAW_TOKEN);

        assertThat(legacy.getFamilyId()).isEqualTo("ses_legacy");
        verify(tokenIssuer).issue(user, "ses_legacy");
    }

    @Test
    @DisplayName("Should revoke the whole family and audit when a rotated token is presented again")
    void reuseRevokesTheFamily() {
        Session reused = session("ses_1", "ses_1");
        reused.setRotatedAt(clock.instant().minusSeconds(60));
        Session latest = session("ses_2", "ses_1");
        stored(reused);
        when(sessionRepository.findByFamilyId("ses_1")).thenReturn(List.of(reused, latest));

        assertInvalid(() -> service.refresh(RAW_TOKEN), "AUTH_011");

        assertThat(reused.getRevokeAt()).isEqualTo(clock.instant());
        assertThat(latest.getRevokeAt()).isEqualTo(clock.instant());
        Instant accessTokensExpireAt = clock.instant().plus(AuthConstants.ACCESS_TOKEN_TTL);
        verify(revocationStore).revokeSession("ses_1", accessTokensExpireAt);
        verify(revocationStore).revokeSession("ses_2", accessTokensExpireAt);
        verify(audit).record("usr_1", AuthAuditRecorder.ACTION_LOGOUT,
                AuthAuditRecorder.ENTITY_REFRESH_REUSE, AuthAuditRecorder.OUTCOME_FAILURE);
        verify(tokenIssuer, never()).issue(any(), any());
    }

    @Test
    @DisplayName("Should keep the original revoke time of sessions that were already revoked")
    void reuseKeepsEarlierRevokeTime() {
        Session reused = session("ses_1", "ses_1");
        reused.setRotatedAt(clock.instant().minusSeconds(60));
        Instant earlier = clock.instant().minusSeconds(30);
        reused.setRevokeAt(earlier);
        stored(reused);
        when(sessionRepository.findByFamilyId("ses_1")).thenReturn(List.of());

        assertInvalid(() -> service.refresh(RAW_TOKEN), "AUTH_011");

        assertThat(reused.getRevokeAt()).isEqualTo(earlier);
        verify(revocationStore).revokeSession(eq("ses_1"), any());
    }

    @Test
    @DisplayName("Should reject a missing, blank or unknown refresh token with the same error")
    void rejectsMissingOrUnknownTokens() {
        when(sessionRepository.findByRefreshToken(anyString())).thenReturn(Optional.empty());

        assertInvalid(() -> service.refresh(null), "AUTH_011");
        assertInvalid(() -> service.refresh("  "), "AUTH_011");
        assertInvalid(() -> service.refresh("some-other-token"), "AUTH_011");

        verifyNoInteractions(tokenIssuer, revocationStore, audit);
    }

    @Test
    @DisplayName("Should reject an expired refresh token")
    void rejectsExpiredToken() {
        Session expired = session("ses_1", "ses_1");
        expired.setExpiredAt(clock.instant());
        stored(expired);

        assertInvalid(() -> service.refresh(RAW_TOKEN), "AUTH_011");

        assertThat(expired.getRotatedAt()).isNull();
        verify(tokenIssuer, never()).issue(any(), any());
    }

    @Test
    @DisplayName("Should reject a revoked refresh token without treating it as reuse")
    void rejectsRevokedToken() {
        Session revoked = session("ses_1", "ses_1");
        revoked.setRevokeAt(clock.instant().minusSeconds(5));
        stored(revoked);

        assertInvalid(() -> service.refresh(RAW_TOKEN), "AUTH_011");

        verify(sessionRepository, never()).findByFamilyId(anyString());
        verifyNoInteractions(revocationStore, audit);
    }

    @Test
    @DisplayName("Should refuse to refresh a disabled account and leave the session untouched")
    void rejectsDisabledAccount() {
        user.setIsActive(false);
        Session current = session("ses_1", "ses_1");
        stored(current);

        assertInvalid(() -> service.refresh(RAW_TOKEN), "AUTH_003");

        assertThat(current.getRotatedAt()).isNull();
        verify(tokenIssuer, never()).issue(any(), any());
    }
}
