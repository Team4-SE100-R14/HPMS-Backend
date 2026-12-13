package com.hpms.service.auth.impl;

import com.hpms.constant.AuditConstants;
import com.hpms.constant.AuthConstants;
import com.hpms.dto.response.auth.AuthTokenResponse;
import com.hpms.dto.response.auth.WorkstationLockStatusResponse;
import com.hpms.entity.auth.Session;
import com.hpms.entity.auth.UserAccount;
import com.hpms.exception.AppException;
import com.hpms.exception.AuthErrorCode;
import com.hpms.repository.auth.SessionRepository;
import com.hpms.service.auth.IssuedTokens;
import com.hpms.service.auth.SessionService;
import com.hpms.service.security.audit.AuthAuditRecorder;
import com.hpms.service.security.token.SessionTokenIssuer;
import com.hpms.service.security.workstation.WorkstationLockStore;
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
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link WorkstationLockServiceImpl} covering UC-AUTH-04 rules.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class WorkstationLockServiceImplTest {

    private static final String RAW_COOKIE = "refresh-cookie-value";

    @Mock private SessionRepository sessionRepository;
    @Mock private SessionService sessionService;
    @Mock private SessionTokenIssuer tokenIssuer;
    @Mock private WorkstationLockStore lockStore;
    @Mock private PasswordEncoder passwordEncoder;
    @Mock private AuthAuditRecorder audit;

    private MutableClock clock;
    private WorkstationLockServiceImpl service;
    private UserAccount doctor;
    private Session activeSession;
    private IssuedTokens rotatedTokens;

    /** Prepares an active doctor session and rotated token fixture. */
    @BeforeEach
    void setUp() {
        clock = new MutableClock(Instant.parse("2026-12-13T10:00:00Z"));
        service = new WorkstationLockServiceImpl(sessionRepository, sessionService, tokenIssuer,
                lockStore, passwordEncoder, audit, clock);
        doctor = UserAccount.builder().userId("usr_doc").username("bs_an")
                .passwordHash("{argon2}hash").role("DOCTOR").isActive(true).build();
        activeSession = Session.builder().id("ses_1").familyId("ses_1").user(doctor)
                .refreshToken(SecretTokenUtil.sha256Hex(RAW_COOKIE))
                .createdAt(clock.instant().minus(Duration.ofMinutes(5)))
                .expiredAt(clock.instant().plus(Duration.ofDays(7)))
                .build();
        rotatedTokens = new IssuedTokens(
                new AuthTokenResponse("new.jwt", "Bearer", 900, "DOCTOR", null),
                "new-cookie", AuthConstants.REFRESH_TOKEN_TTL);
        when(sessionRepository.findById("ses_1")).thenReturn(Optional.of(activeSession));
        when(sessionRepository.findByIdForUpdate("ses_1")).thenReturn(Optional.of(activeSession));
        when(sessionRepository.findByRefreshToken(SecretTokenUtil.sha256Hex(RAW_COOKIE)))
                .thenReturn(Optional.of(activeSession));
        when(sessionRepository.findByRefreshTokenReadOnly(SecretTokenUtil.sha256Hex(RAW_COOKIE)))
                .thenReturn(Optional.of(activeSession));
        when(tokenIssuer.issue(doctor, "ses_1")).thenReturn(rotatedTokens);
    }

    /** Verifies clinical staff get 15-minute idle threshold and admin gets 10-minute threshold. */
    @Test
    @DisplayName("Lock stores session lock and returns role-specific inactivity timeout")
    void shouldLockStaffSessionWithRoleTimeout() {
        when(lockStore.isSessionLocked("ses_1")).thenReturn(true);

        WorkstationLockStatusResponse docStatus = service.lock("usr_doc", "ses_1", "DOCTOR");

        assertThat(docStatus.locked()).isTrue();
        assertThat(docStatus.maxAttempts()).isEqualTo(5);
        assertThat(docStatus.inactivityTimeoutSeconds()).isEqualTo(900);
        verify(lockStore).lockSession("ses_1", activeSession.getExpiredAt());
        verify(audit).record("usr_doc", AuditConstants.ACTION_LOCK,
                AuditConstants.ENTITY_WORKSTATION_LOCK, AuditConstants.OUTCOME_SUCCESS);

        UserAccount admin = UserAccount.builder().userId("usr_adm").username("admin")
                .passwordHash("h").role("ADMIN").isActive(true).build();
        Session adminSession = Session.builder().id("ses_adm").familyId("ses_adm").user(admin)
                .refreshToken("h2").createdAt(clock.instant()).expiredAt(clock.instant().plus(Duration.ofDays(7)))
                .build();
        when(sessionRepository.findById("ses_adm")).thenReturn(Optional.of(adminSession));
        when(lockStore.isSessionLocked("ses_adm")).thenReturn(true);

        WorkstationLockStatusResponse adminStatus = service.lock("usr_adm", "ses_adm", "ADMIN");
        assertThat(adminStatus.inactivityTimeoutSeconds()).isEqualTo(600);
    }

    /** Verifies patient accounts are forbidden from workstation locking. */
    @Test
    @DisplayName("Rejects workstation lock for patient role with AUTH_018")
    void shouldRejectPatientLock() {
        assertThatThrownBy(() -> service.lock("usr_pat", "ses_p", "PATIENT"))
                .isInstanceOfSatisfying(AppException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo(AuthErrorCode.WORKSTATION_LOCK_FORBIDDEN.code()));
    }

    /** Verifies successful password unlock using the refresh cookie rotates the session and clears lock state. */
    @Test
    @DisplayName("Unlocks session and issues rotated tokens even when called via refresh cookie only")
    void shouldUnlockWithValidPasswordAndCookie() {
        when(lockStore.isSessionLocked("ses_1")).thenReturn(true);
        when(passwordEncoder.matches("Secret@123", "{argon2}hash")).thenReturn(true);

        IssuedTokens result = service.unlock(null, null, RAW_COOKIE, "Secret@123");

        assertThat(result).isSameAs(rotatedTokens);
        assertThat(activeSession.getRotatedAt()).isEqualTo(clock.instant());
        verify(lockStore).clearLock("ses_1");
        verify(sessionRepository).save(activeSession);
        verify(audit).record("usr_doc", AuditConstants.ACTION_UPDATE,
                AuditConstants.ENTITY_WORKSTATION_UNLOCK, AuditConstants.OUTCOME_SUCCESS);
    }

    /** Verifies attempts 1 through 4 reject without revoking the session, while attempt 5 revokes the family. */
    @Test
    @DisplayName("Revokes session family after 5 consecutive failed unlock passwords")
    void shouldRevokeSessionOnFifthFailedUnlockAttempt() {
        when(lockStore.isSessionLocked("ses_1")).thenReturn(true);
        when(passwordEncoder.matches(any(), eq("{argon2}hash"))).thenReturn(false);
        when(lockStore.recordFailedUnlockAttempt("ses_1", AuthConstants.WORKSTATION_LOCK_TTL))
                .thenReturn(1, 2, 3, 4, 5);

        for (int attempt = 1; attempt <= 4; attempt++) {
            assertThatThrownBy(() -> service.unlock("usr_doc", "ses_1", null, "wrong"))
                    .isInstanceOfSatisfying(AppException.class, ex ->
                            assertThat(ex.getCode()).isEqualTo(AuthErrorCode.WORKSTATION_UNLOCK_INVALID.code()));
        }
        verify(sessionService, never()).revokeSessionFamily(any());

        assertThatThrownBy(() -> service.unlock("usr_doc", "ses_1", null, "wrong"))
                .isInstanceOfSatisfying(AppException.class, ex ->
                        assertThat(ex.getCode()).isEqualTo(AuthErrorCode.WORKSTATION_UNLOCK_ATTEMPTS_EXCEEDED.code()));

        verify(sessionService).revokeSessionFamily(activeSession);
        verify(lockStore).clearLock("ses_1");
        verify(audit).record("usr_doc", AuditConstants.ACTION_AUTO_LOCK,
                AuditConstants.ENTITY_WORKSTATION_UNLOCK, AuditConstants.OUTCOME_SUCCESS);
    }

    /** Verifies unlocking an unlocked session fails with AUTH_015. */
    @Test
    @DisplayName("Rejects unlock when workstation is not locked")
    void shouldRejectUnlockWhenNotLocked() {
        when(lockStore.isSessionLocked("ses_1")).thenReturn(false);

        assertThatThrownBy(() -> service.unlock("usr_doc", "ses_1", null, "Secret@123"))
                .isInstanceOfSatisfying(AppException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo(AuthErrorCode.WORKSTATION_NOT_LOCKED.code()));
    }

    /** Verifies reading lock status via refresh cookie reports locked state and failure count. */
    @Test
    @DisplayName("Reads workstation lock status using non-locking refresh token query")
    void shouldReadStatusViaRefreshCookie() {
        when(lockStore.isSessionLocked("ses_1")).thenReturn(true);
        when(lockStore.getFailedUnlockAttempts("ses_1")).thenReturn(3);

        WorkstationLockStatusResponse status = service.status(null, null, RAW_COOKIE);

        assertThat(status.locked()).isTrue();
        assertThat(status.failedAttempts()).isEqualTo(3);
        assertThat(status.maxAttempts()).isEqualTo(5);
        verify(sessionRepository).findByRefreshTokenReadOnly(SecretTokenUtil.sha256Hex(RAW_COOKIE));
    }
}
