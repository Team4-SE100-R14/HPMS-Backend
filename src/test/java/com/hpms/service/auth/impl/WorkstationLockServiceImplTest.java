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
import com.hpms.service.security.workstation.WorkstationLockGuard;
import com.hpms.service.security.workstation.WorkstationLockedEvent;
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
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link WorkstationLockServiceImpl} covering the workstation lock rules.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class WorkstationLockServiceImplTest {

    private static final String RAW_COOKIE = "refresh-cookie-value";
    private static final List<String> FAMILY_SESSION_IDS = List.of("ses_1", "ses_older");

    @Mock private SessionRepository sessionRepository;
    @Mock private SessionService sessionService;
    @Mock private SessionTokenIssuer tokenIssuer;
    @Mock private WorkstationLockGuard lockGuard;
    @Mock private ApplicationEventPublisher events;
    @Mock private PasswordEncoder passwordEncoder;
    @Mock private AuthAuditRecorder audit;
    @Mock private PlatformTransactionManager transactionManager;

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
                lockGuard, passwordEncoder, audit, events, clock, transactionManager);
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
        when(sessionRepository.findByRefreshToken(SecretTokenUtil.sha256Hex(RAW_COOKIE)))
                .thenReturn(Optional.of(activeSession));
        when(sessionRepository.findByRefreshTokenReadOnly(SecretTokenUtil.sha256Hex(RAW_COOKIE)))
                .thenReturn(Optional.of(activeSession));
        when(sessionRepository.findRecentSessionIdsOfFamily("ses_1", clock.instant()
                .minus(AuthConstants.ACCESS_TOKEN_TTL).minus(AuthConstants.ACCESS_TOKEN_CLOCK_SKEW)))
                .thenReturn(FAMILY_SESSION_IDS);
        when(tokenIssuer.issue(doctor, "ses_1")).thenReturn(rotatedTokens);
    }

    /** Verifies clinical staff get the 15-minute idle threshold and admins the 10-minute one. */
    @Test
    @DisplayName("Lock writes the lock on the session row, closes its streams and returns the role timeout")
    void shouldLockStaffSessionWithRoleTimeout() {
        activeSession.setUnlockFailedAttempts(3);

        WorkstationLockStatusResponse docStatus = service.lock("usr_doc", "ses_1", "DOCTOR");

        assertThat(docStatus.locked()).isTrue();
        assertThat(docStatus.failedAttempts()).isZero();
        assertThat(docStatus.maxAttempts()).isEqualTo(5);
        assertThat(docStatus.inactivityTimeoutSeconds()).isEqualTo(900);
        assertThat(activeSession.getWorkstationLockedAt()).isEqualTo(clock.instant());
        assertThat(activeSession.getUnlockFailedAttempts()).isZero();
        verify(sessionRepository).save(activeSession);
        verify(lockGuard).rememberAfterCommit(FAMILY_SESSION_IDS, true);
        verify(events).publishEvent(new WorkstationLockedEvent(FAMILY_SESSION_IDS));
        verify(audit).record("usr_doc", AuditConstants.ACTION_LOCK,
                AuditConstants.ENTITY_WORKSTATION_LOCK, AuditConstants.OUTCOME_SUCCESS);

        UserAccount admin = UserAccount.builder().userId("usr_adm").username("admin")
                .passwordHash("h").role("ADMIN").isActive(true).build();
        Session adminSession = Session.builder().id("ses_adm").familyId("ses_adm").user(admin)
                .refreshToken("h2").createdAt(clock.instant()).expiredAt(clock.instant().plus(Duration.ofDays(7)))
                .build();
        when(sessionRepository.findById("ses_adm")).thenReturn(Optional.of(adminSession));

        WorkstationLockStatusResponse adminStatus = service.lock("usr_adm", "ses_adm", "ADMIN");
        assertThat(adminStatus.inactivityTimeoutSeconds()).isEqualTo(600);
    }

    /** Verifies a version conflict does not leave the screen open: the lock is tried again in a new transaction. */
    @Test
    @DisplayName("Lock is tried again when another request changed the session, and gives up after three tries")
    void shouldRetryLockOnVersionConflict() {
        var conflict = new ObjectOptimisticLockingFailureException(Session.class, "ses_1");
        when(sessionRepository.save(activeSession)).thenThrow(conflict).thenReturn(activeSession);
        when(sessionRepository.findById("ses_1")).thenAnswer(call -> {
            activeSession.setWorkstationLockedAt(null);
            return Optional.of(activeSession);
        });

        assertThat(service.lock("usr_doc", "ses_1", "DOCTOR").locked()).isTrue();
        verify(transactionManager).rollback(any());
        verify(transactionManager).commit(any());

        doThrow(conflict).when(sessionRepository).save(activeSession);
        assertThatThrownBy(() -> service.lock("usr_doc", "ses_1", "DOCTOR")).isSameAs(conflict);
        verify(sessionRepository, times(5)).save(activeSession);
    }

    /** Verifies locking again keeps the original lock time and the wrong-password count. */
    @Test
    @DisplayName("Locking an already locked session does not reset its wrong-password count")
    void shouldKeepAttemptsWhenLockedAgain() {
        Instant lockedAt = clock.instant().minus(Duration.ofMinutes(2));
        activeSession.setWorkstationLockedAt(lockedAt);
        activeSession.setUnlockFailedAttempts(4);

        WorkstationLockStatusResponse status = service.lock("usr_doc", "ses_1", "DOCTOR");

        assertThat(status.failedAttempts()).isEqualTo(4);
        assertThat(activeSession.getWorkstationLockedAt()).isEqualTo(lockedAt);
        verify(sessionRepository, never()).save(any());
    }

    /** Verifies patient accounts are forbidden from workstation locking. */
    @Test
    @DisplayName("Rejects workstation lock for patient role with AUTH_018")
    void shouldRejectPatientLock() {
        assertThatThrownBy(() -> service.lock("usr_pat", "ses_p", "PATIENT"))
                .isInstanceOfSatisfying(AppException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo(AuthErrorCode.WORKSTATION_LOCK_FORBIDDEN.code()));
    }

    /** Verifies a right password through the refresh cookie unlocks, rotates the session and issues tokens. */
    @Test
    @DisplayName("Unlocks session and issues rotated tokens even when called via refresh cookie only")
    void shouldUnlockWithValidPasswordAndCookie() {
        activeSession.setWorkstationLockedAt(clock.instant().minus(Duration.ofMinutes(20)));
        activeSession.setUnlockFailedAttempts(2);
        when(passwordEncoder.matches("Secret@123", "{argon2}hash")).thenReturn(true);

        IssuedTokens result = service.unlock(null, null, RAW_COOKIE, "Secret@123");

        assertThat(result).isSameAs(rotatedTokens);
        assertThat(activeSession.isWorkstationLocked()).isFalse();
        assertThat(activeSession.getUnlockFailedAttempts()).isZero();
        assertThat(activeSession.getRotatedAt()).isEqualTo(clock.instant());
        verify(sessionRepository).save(activeSession);
        verify(lockGuard).rememberAfterCommit(FAMILY_SESSION_IDS, false);
        verify(audit).record("usr_doc", AuditConstants.ACTION_UPDATE,
                AuditConstants.ENTITY_WORKSTATION_UNLOCK, AuditConstants.OUTCOME_SUCCESS);
    }

    /** Verifies wrong passwords 1 to 4 are counted on the row and the 5th revokes the session family. */
    @Test
    @DisplayName("Revokes session family after 5 consecutive failed unlock passwords")
    void shouldRevokeSessionOnFifthFailedUnlockAttempt() {
        activeSession.setWorkstationLockedAt(clock.instant());
        when(passwordEncoder.matches(any(), eq("{argon2}hash"))).thenReturn(false);

        for (int attempt = 1; attempt <= 4; attempt++) {
            assertThatThrownBy(() -> service.unlock("usr_doc", "ses_1", null, "wrong"))
                    .isInstanceOfSatisfying(AppException.class, ex ->
                            assertThat(ex.getCode()).isEqualTo(AuthErrorCode.WORKSTATION_UNLOCK_INVALID.code()));
            assertThat(activeSession.getUnlockFailedAttempts()).isEqualTo(attempt);
        }
        verify(sessionService, never()).revokeSessionFamily(any());

        assertThatThrownBy(() -> service.unlock("usr_doc", "ses_1", null, "wrong"))
                .isInstanceOfSatisfying(AppException.class, ex ->
                        assertThat(ex.getCode()).isEqualTo(AuthErrorCode.WORKSTATION_UNLOCK_ATTEMPTS_EXCEEDED.code()));

        assertThat(activeSession.getUnlockFailedAttempts()).isEqualTo(5);
        verify(sessionService).revokeSessionFamily(activeSession);
        verify(tokenIssuer, never()).issue(any(), any());
        verify(audit).record("usr_doc", AuditConstants.ACTION_AUTO_LOCK,
                AuditConstants.ENTITY_WORKSTATION_UNLOCK, AuditConstants.OUTCOME_SUCCESS);
    }

    /** Verifies unlocking an unlocked session fails with AUTH_015. */
    @Test
    @DisplayName("Rejects unlock when workstation is not locked")
    void shouldRejectUnlockWhenNotLocked() {
        assertThatThrownBy(() -> service.unlock("usr_doc", "ses_1", null, "Secret@123"))
                .isInstanceOfSatisfying(AppException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo(AuthErrorCode.WORKSTATION_NOT_LOCKED.code()));
        verify(passwordEncoder, never()).matches(any(), any());
    }

    /** Verifies the status read through the refresh cookie reports the lock and the count from the row. */
    @Test
    @DisplayName("Reads workstation lock status from the session row using the non-locking query")
    void shouldReadStatusViaRefreshCookie() {
        activeSession.setWorkstationLockedAt(clock.instant());
        activeSession.setUnlockFailedAttempts(3);

        WorkstationLockStatusResponse status = service.status(null, null, RAW_COOKIE);

        assertThat(status.locked()).isTrue();
        assertThat(status.failedAttempts()).isEqualTo(3);
        assertThat(status.maxAttempts()).isEqualTo(5);
        verify(sessionRepository).findByRefreshTokenReadOnly(SecretTokenUtil.sha256Hex(RAW_COOKIE));
    }

    /** Verifies a token of another user cannot act on the session. */
    @Test
    @DisplayName("Rejects unlock when the token user does not own the session")
    void shouldRejectForeignSession() {
        activeSession.setWorkstationLockedAt(clock.instant());

        assertThatThrownBy(() -> service.unlock("usr_other", "ses_1", null, "Secret@123"))
                .isInstanceOfSatisfying(AppException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo(AuthErrorCode.REFRESH_TOKEN_INVALID.code()));
    }
}
