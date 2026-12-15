package com.hpms.service.auth.impl;

import com.hpms.constant.AuditConstants;
import com.hpms.constant.AuthConstants;
import com.hpms.dto.response.auth.AuthTokenResponse;
import com.hpms.entity.auth.Session;
import com.hpms.entity.auth.UserAccount;
import com.hpms.exception.AppException;
import com.hpms.repository.auth.SessionRepository;
import com.hpms.service.auth.IssuedTokens;
import com.hpms.service.security.audit.AuthAuditRecorder;
import com.hpms.service.security.token.SessionTokenIssuer;
import com.hpms.service.security.token.TokenRevocationStore;
import com.hpms.support.MutableClock;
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
import static org.mockito.Mockito.atLeastOnce;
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
        verify(audit).record("usr_1", AuditConstants.ACTION_LOGOUT,
                AuditConstants.ENTITY_REFRESH_REUSE, AuditConstants.OUTCOME_FAILURE);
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

    // ------------------------------------------------------------------
    // Logout
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Logout should end the whole token family of the session and block its access tokens")
    void logoutEndsTheFamilyOfTheSession() {
        Session rotated = session("ses_1", "ses_1");
        rotated.setRotatedAt(clock.instant().minusSeconds(60));
        Session current = session("ses_2", "ses_1");
        when(sessionRepository.findById("ses_2")).thenReturn(Optional.of(current));
        when(sessionRepository.findByFamilyId("ses_1")).thenReturn(List.of(rotated, current));

        service.logout("usr_1", "ses_2", false);

        assertThat(rotated.getRevokeAt()).isEqualTo(clock.instant());
        assertThat(current.getRevokeAt()).isEqualTo(clock.instant());
        Instant accessTokensExpireAt = clock.instant().plus(AuthConstants.ACCESS_TOKEN_TTL);
        verify(revocationStore).revokeSession("ses_1", accessTokensExpireAt);
        verify(revocationStore, atLeastOnce()).revokeSession("ses_2", accessTokensExpireAt);
        verify(sessionRepository, never()).findByUser_UserIdAndRevokeAtIsNullAndExpiredAtAfter(anyString(), any());
        verify(audit).record("usr_1", AuditConstants.ACTION_LOGOUT, AuditConstants.ENTITY_LOGOUT,
                AuditConstants.OUTCOME_SUCCESS);
    }

    @Test
    @DisplayName("Logout from all devices should end every active session of the user")
    void logoutAllDevicesEndsEveryActiveSession() {
        Session laptop = session("ses_laptop", "ses_laptop");
        Session phone = session("ses_phone", "ses_phone");
        when(sessionRepository.findByUser_UserIdAndRevokeAtIsNullAndExpiredAtAfter("usr_1", clock.instant()))
                .thenReturn(List.of(laptop, phone));

        service.logout("usr_1", "ses_laptop", true);

        assertThat(laptop.getRevokeAt()).isEqualTo(clock.instant());
        assertThat(phone.getRevokeAt()).isEqualTo(clock.instant());
        Instant accessTokensExpireAt = clock.instant().plus(AuthConstants.ACCESS_TOKEN_TTL);
        verify(revocationStore, atLeastOnce()).revokeSession("ses_laptop", accessTokensExpireAt);
        verify(revocationStore).revokeSession("ses_phone", accessTokensExpireAt);
        verify(sessionRepository, never()).findByFamilyId(anyString());
        verify(audit).record("usr_1", AuditConstants.ACTION_LOGOUT, AuditConstants.ENTITY_LOGOUT_ALL,
                AuditConstants.OUTCOME_SUCCESS);
    }

    @Test
    @DisplayName("Logout should still block the presented token when its session row no longer exists")
    void logoutIsIdempotentForUnknownSessions() {
        when(sessionRepository.findById("ses_gone")).thenReturn(Optional.empty());

        service.logout("usr_1", "ses_gone", false);

        verify(revocationStore).revokeSession("ses_gone", clock.instant().plus(AuthConstants.ACCESS_TOKEN_TTL));
        verify(audit).record("usr_1", AuditConstants.ACTION_LOGOUT, AuditConstants.ENTITY_LOGOUT,
                AuditConstants.OUTCOME_SUCCESS);
    }

    @Test
    @DisplayName("Logout should never touch a session that belongs to another user")
    void logoutIgnoresSessionsOfOtherUsers() {
        UserAccount other = UserAccount.builder().userId("usr_other").username("other").passwordHash("x")
                .role("NURSE").isActive(true).build();
        Session foreign = session("ses_foreign", "ses_foreign");
        foreign.setUser(other);
        when(sessionRepository.findById("ses_foreign")).thenReturn(Optional.of(foreign));

        service.logout("usr_1", "ses_foreign", false);

        assertThat(foreign.getRevokeAt()).isNull();
        verify(sessionRepository, never()).findByFamilyId(anyString());
    }

    @Test
    @DisplayName("Logout should keep the original revoke time of sessions that were already revoked")
    void logoutKeepsEarlierRevokeTime() {
        Session current = session("ses_1", "ses_1");
        Instant earlier = clock.instant().minusSeconds(30);
        current.setRevokeAt(earlier);
        when(sessionRepository.findById("ses_1")).thenReturn(Optional.of(current));
        when(sessionRepository.findByFamilyId("ses_1")).thenReturn(List.of(current));

        service.logout("usr_1", "ses_1", false);

        assertThat(current.getRevokeAt()).isEqualTo(earlier);
    }

    @Test
    @DisplayName("Refresh should be rejected with AUTH_014 while the workstation session is locked")
    void refreshRejectedWhileWorkstationLocked() {
        Session current = session("ses_1", "ses_1");
        current.setWorkstationLockedAt(clock.instant().minusSeconds(60));
        stored(current);

        assertInvalid(() -> service.refresh(RAW_TOKEN), "AUTH_014");
        verifyNoInteractions(tokenIssuer);
    }

    @Test
    @DisplayName("Logout by refresh token should end a locked session whose access token has expired")
    void logoutByRefreshTokenEndsLockedSession() {
        Session current = session("ses_1", "ses_1");
        current.setWorkstationLockedAt(clock.instant().minusSeconds(3600));
        stored(current);
        when(sessionRepository.findById("ses_1")).thenReturn(Optional.of(current));
        when(sessionRepository.findByFamilyId("ses_1")).thenReturn(List.of(current));

        service.logoutByRefreshToken(RAW_TOKEN, false);

        assertThat(current.getRevokeAt()).isEqualTo(clock.instant());
        assertThat(current.isWorkstationLocked()).isFalse();
    }

    @Test
    @DisplayName("Logout by refresh token should reject a missing token and end the family of a reused one")
    void logoutByRefreshTokenRejectsUnusableTokens() {
        assertInvalid(() -> service.logoutByRefreshToken(null, false), "AUTH_011");

        Session rotated = session("ses_1", "ses_1");
        rotated.setRotatedAt(clock.instant().minusSeconds(60));
        Session current = session("ses_2", "ses_1");
        stored(rotated);
        when(sessionRepository.findByFamilyId("ses_1")).thenReturn(List.of(rotated, current));

        assertInvalid(() -> service.logoutByRefreshToken(RAW_TOKEN, false), "AUTH_011");
        assertThat(current.getRevokeAt()).isEqualTo(clock.instant());
    }

    @Test
    @DisplayName("Logout should clear the workstation lock of the ended session")
    void logoutClearsWorkstationLock() {
        Session current = session("ses_1", "ses_1");
        current.setWorkstationLockedAt(clock.instant().minusSeconds(60));
        current.setUnlockFailedAttempts(2);
        when(sessionRepository.findById("ses_1")).thenReturn(Optional.of(current));
        when(sessionRepository.findByFamilyId("ses_1")).thenReturn(List.of(current));

        service.logout("usr_1", "ses_1", false);

        assertThat(current.isWorkstationLocked()).isFalse();
        assertThat(current.getUnlockFailedAttempts()).isZero();
    }
}
