package com.hpms.service.auth.impl;

import com.hpms.constant.AuditConstants;
import com.hpms.dto.request.auth.LoginRequest;
import com.hpms.dto.response.auth.LoginResponse;
import com.hpms.dto.response.auth.MfaSetupResponse;
import com.hpms.entity.auth.MfaRecoveryCode;
import com.hpms.entity.auth.Session;
import com.hpms.entity.auth.UserAccount;
import com.hpms.enums.MfaStep;
import com.hpms.exception.AppException;
import com.hpms.exception.AuthErrorCode;
import com.hpms.repository.auth.MedicalStaffRepository;
import com.hpms.repository.auth.MfaRecoveryCodeRepository;
import com.hpms.repository.auth.SessionRepository;
import com.hpms.repository.auth.UserAccountRepository;
import com.hpms.repository.patient.PatientRepository;
import com.hpms.service.auth.IssuedTokens;
import com.hpms.service.security.audit.AuthAuditRecorder;
import com.hpms.service.security.lockout.LoginAttemptTracker;
import com.hpms.service.security.mfa.MfaSessionStore;
import com.hpms.service.security.notification.SecurityNotifier;
import com.hpms.service.security.token.JwtTokenService;
import com.hpms.service.security.token.SessionTokenIssuer;
import com.hpms.support.MutableClock;
import com.hpms.util.AesGcmCipher;
import com.hpms.util.SecretTokenUtil;
import com.hpms.util.TotpUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AuthServiceImplTest {

    private static final String USER_ID = "usr_doctor_001";
    private static final String USERNAME = "doctor_john";

    @Mock private UserAccountRepository userRepository;
    @Mock private MedicalStaffRepository medicalStaffRepository;
    @Mock private PatientRepository patientRepository;
    @Mock private SessionRepository sessionRepository;
    @Mock private MfaRecoveryCodeRepository recoveryCodeRepository;
    @Mock private PasswordEncoder passwordEncoder;
    @Mock private JwtTokenService jwtTokenService;
    @Mock private AuthAuditRecorder audit;
    @Mock private SecurityNotifier notifier;

    private MutableClock clock;
    private LoginAttemptTracker loginAttempts;
    private MfaSessionStore mfaSessions;
    private AesGcmCipher cipher;
    private AuthServiceImpl service;
    private UserAccount user;

    @BeforeEach
    void setUp() {
        clock = new MutableClock(Instant.parse("2026-11-03T08:00:00Z"));
        loginAttempts = new LoginAttemptTracker(clock);
        mfaSessions = new MfaSessionStore(clock);
        cipher = new AesGcmCipher(new byte[32]);

        when(passwordEncoder.encode(anyString())).thenReturn("dummy-hash");
        when(passwordEncoder.matches(anyString(), eq("stored-hash"))).thenAnswer(
                invocation -> "Password@123".equals(invocation.getArgument(0)));
        when(jwtTokenService.issueMfaPendingToken(anyString(), anyString())).thenReturn("mfa-token");
        when(jwtTokenService.issueAccessToken(anyString(), anyString(), anyString(), anyList()))
                .thenReturn("access-token");

        SessionTokenIssuer sessionTokenIssuer =
                new SessionTokenIssuer(sessionRepository, medicalStaffRepository, jwtTokenService, clock);
        service = new AuthServiceImpl(userRepository, medicalStaffRepository, patientRepository,
                sessionTokenIssuer, recoveryCodeRepository, passwordEncoder,
                loginAttempts, mfaSessions, jwtTokenService, cipher, audit, notifier, clock);

        user = UserAccount.builder()
                .userId(USER_ID)
                .username(USERNAME)
                .passwordHash("stored-hash")
                .role("DOCTOR")
                .build();
        when(userRepository.findByUsername(USERNAME)).thenReturn(Optional.of(user));
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user));
    }

    // ---------------- password step ----------------

    @Test
    @DisplayName("Should return the generic error for an unknown username and still hash-compare")
    void shouldRejectUnknownUsernameGenerically() {
        when(userRepository.findByUsername("ghost")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.login(new LoginRequest("ghost", "Password@123")))
                .isInstanceOfSatisfying(AppException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo(AuthErrorCode.INVALID_CREDENTIALS.code()));

        verify(passwordEncoder).matches("Password@123", "dummy-hash");
    }

    @Test
    @DisplayName("Should lock on the 5th wrong password and refuse even the correct password afterwards")
    void shouldLockAfterFiveWrongPasswords() {
        for (int i = 1; i <= 4; i++) {
            assertThatThrownBy(() -> service.login(new LoginRequest(USERNAME, "wrong")))
                    .isInstanceOfSatisfying(AppException.class,
                            ex -> assertThat(ex.getCode()).isEqualTo(AuthErrorCode.INVALID_CREDENTIALS.code()));
        }
        assertThatThrownBy(() -> service.login(new LoginRequest(USERNAME, "wrong")))
                .isInstanceOfSatisfying(AppException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo(AuthErrorCode.ACCOUNT_LOCKED.code()));

        verify(audit).record(USER_ID, AuditConstants.ACTION_AUTO_LOCK,
                AuditConstants.ENTITY_PASSWORD, AuditConstants.OUTCOME_SUCCESS);

        assertThatThrownBy(() -> service.login(new LoginRequest(USERNAME, "Password@123")))
                .isInstanceOfSatisfying(AppException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo(AuthErrorCode.ACCOUNT_LOCKED.code()));
    }

    @Test
    @DisplayName("Should reject a disabled account only after the password is verified")
    void shouldRejectDisabledAccount() {
        user.setIsActive(false);

        assertThatThrownBy(() -> service.login(new LoginRequest(USERNAME, "Password@123")))
                .isInstanceOfSatisfying(AppException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo(AuthErrorCode.ACCOUNT_DISABLED.code()));
    }

    @Test
    @DisplayName("Should send an unenrolled account to MFA setup without creating a session")
    void shouldRouteUnenrolledAccountToSetup() {
        LoginResponse response = service.login(new LoginRequest(USERNAME, "Password@123"));

        assertThat(response.nextStep()).isEqualTo(MfaStep.MFA_SETUP);
        assertThat(response.mfaToken()).isEqualTo("mfa-token");
        assertThat(response.expiresInSeconds()).isEqualTo(600);
        verify(sessionRepository, never()).save(any());
        verify(jwtTokenService, never()).issueAccessToken(anyString(), anyString(), anyString(), anyList());
    }

    @Test
    @DisplayName("Should send an enrolled account to MFA verification")
    void shouldRouteEnrolledAccountToVerify() {
        enroll("JBSWY3DPEHPK3PXP");

        LoginResponse response = service.login(new LoginRequest(USERNAME, "Password@123"));

        assertThat(response.nextStep()).isEqualTo(MfaStep.MFA_VERIFY);
    }

    @Test
    @DisplayName("Should accept a staff code as the login identifier")
    void shouldLoginWithStaffCode() {
        when(medicalStaffRepository.findAccountByStaffId("stf_doctor_001")).thenReturn(Optional.of(user));

        LoginResponse response = service.login(new LoginRequest("stf_doctor_001", "Password@123"));

        assertThat(response.nextStep()).isEqualTo(MfaStep.MFA_SETUP);
        verify(jwtTokenService).issueMfaPendingToken(eq(USER_ID), anyString());
    }

    @Test
    @DisplayName("Should accept a patient code as the login identifier")
    void shouldLoginWithPatientCode() {
        when(patientRepository.findAccountByPatientId("pat_001")).thenReturn(Optional.of(user));

        LoginResponse response = service.login(new LoginRequest("pat_001", "Password@123"));

        assertThat(response.nextStep()).isEqualTo(MfaStep.MFA_SETUP);
    }

    @Test
    @DisplayName("Should prefer the username over staff and patient codes")
    void shouldPreferUsernameLookup() {
        service.login(new LoginRequest(USERNAME, "Password@123"));

        verify(medicalStaffRepository, never()).findAccountByStaffId(anyString());
        verify(patientRepository, never()).findAccountByPatientId(anyString());
    }

    @Test
    @DisplayName("Should count failures per account across username, staff code and patient code")
    void shouldShareLockoutAcrossIdentifiers() {
        when(medicalStaffRepository.findAccountByStaffId("stf_doctor_001")).thenReturn(Optional.of(user));
        when(patientRepository.findAccountByPatientId("pat_001")).thenReturn(Optional.of(user));
        String[] identifiers = {USERNAME, "stf_doctor_001", "pat_001", USERNAME};

        for (String identifier : identifiers) {
            assertThatThrownBy(() -> service.login(new LoginRequest(identifier, "wrong")))
                    .isInstanceOfSatisfying(AppException.class,
                            ex -> assertThat(ex.getCode()).isEqualTo(AuthErrorCode.INVALID_CREDENTIALS.code()));
        }
        assertThatThrownBy(() -> service.login(new LoginRequest("stf_doctor_001", "wrong")))
                .isInstanceOfSatisfying(AppException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo(AuthErrorCode.ACCOUNT_LOCKED.code()));
        assertThatThrownBy(() -> service.login(new LoginRequest("pat_001", "Password@123")))
                .isInstanceOfSatisfying(AppException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo(AuthErrorCode.ACCOUNT_LOCKED.code()));
    }

    // ---------------- enrolment ----------------

    @Test
    @DisplayName("Should persist the secret and 8 hashed recovery codes only after a valid first OTP")
    void shouldEnrollAfterValidOtp() {
        String sessionId = startSession();
        MfaSetupResponse setup = service.beginMfaSetup(USER_ID, sessionId);

        assertThat(setup.otpAuthUri()).startsWith("otpauth://totp/HPMS:" + USERNAME);
        assertThat(user.getMfaEnrolled()).isFalse();
        assertThat(user.getMfaSecretEncrypted()).isNull();

        String code = TotpUtil.generateCode(setup.secret(), clock.instant().getEpochSecond());
        IssuedTokens tokens = service.confirmMfaSetup(USER_ID, sessionId, code);

        assertThat(user.getMfaEnrolled()).isTrue();
        assertThat(cipher.decrypt(user.getMfaSecretEncrypted())).isEqualTo(setup.secret());
        assertThat(user.getRecoveryCodeRemaining()).isEqualTo(8);
        assertThat(user.getLastLoginAt()).isEqualTo(clock.instant());

        List<String> plainCodes = tokens.body().recoveryCodes();
        assertThat(plainCodes).hasSize(8).allMatch(c -> c.length() == 10);
        ArgumentCaptor<List<MfaRecoveryCode>> saved = ArgumentCaptor.forClass(List.class);
        verify(recoveryCodeRepository).saveAll(saved.capture());
        assertThat(saved.getValue()).hasSize(8)
                .extracting(MfaRecoveryCode::getCodeHash)
                .containsExactlyInAnyOrderElementsOf(plainCodes.stream().map(SecretTokenUtil::sha256Hex).toList());

        ArgumentCaptor<Session> session = ArgumentCaptor.forClass(Session.class);
        verify(sessionRepository).save(session.capture());
        assertThat(session.getValue().getRefreshToken())
                .isEqualTo(SecretTokenUtil.sha256Hex(tokens.refreshToken()))
                .isNotEqualTo(tokens.refreshToken());
        assertThat(tokens.body().accessToken()).isEqualTo("access-token");
        assertThat(tokens.body().expiresInSeconds()).isEqualTo(900);

        // each login starts a new token family named after its first session, and the token points back to it
        assertThat(session.getValue().getFamilyId()).isEqualTo(session.getValue().getId());
        assertThat(session.getValue().getRotatedAt()).isNull();
        verify(jwtTokenService).issueAccessToken(eq(USER_ID), eq("DOCTOR"), eq(session.getValue().getId()), anyList());

        // the MFA-pending session is single-use
        assertThatThrownBy(() -> service.confirmMfaSetup(USER_ID, sessionId, code))
                .isInstanceOfSatisfying(AppException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo(AuthErrorCode.MFA_SESSION_INVALID.code()));
    }

    @Test
    @DisplayName("Should put the staff member's departments into the access token")
    void shouldIncludeDepartmentsForStaff() {
        enroll(TotpUtil.generateSecret());
        when(medicalStaffRepository.findDepartmentCodesByAccountId(USER_ID))
                .thenReturn(List.of("DEP_EMERGENCY", "DEP_OUTPATIENT"));
        String sessionId = startSession();
        String secret = cipher.decrypt(user.getMfaSecretEncrypted());

        service.verifyMfa(USER_ID, sessionId, TotpUtil.generateCode(secret, clock.instant().getEpochSecond()));

        verify(jwtTokenService).issueAccessToken(eq(USER_ID), eq("DOCTOR"), anyString(),
                eq(List.of("DEP_EMERGENCY", "DEP_OUTPATIENT")));
    }

    @Test
    @DisplayName("Should give patients an empty department list without querying staff departments")
    void shouldSkipDepartmentLookupForPatients() {
        user.setRole("PATIENT");
        enroll(TotpUtil.generateSecret());
        String sessionId = startSession();
        String secret = cipher.decrypt(user.getMfaSecretEncrypted());

        service.verifyMfa(USER_ID, sessionId, TotpUtil.generateCode(secret, clock.instant().getEpochSecond()));

        verify(jwtTokenService).issueAccessToken(eq(USER_ID), eq("PATIENT"), anyString(), eq(List.of()));
        verify(medicalStaffRepository, never()).findDepartmentCodesByAccountId(anyString());
    }

    @Test
    @DisplayName("Should not persist anything when the first OTP is wrong")
    void shouldNotEnrollOnWrongOtp() {
        String sessionId = startSession();
        service.beginMfaSetup(USER_ID, sessionId);

        assertThatThrownBy(() -> service.confirmMfaSetup(USER_ID, sessionId, "000000"))
                .isInstanceOfSatisfying(AppException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo(AuthErrorCode.MFA_CODE_INVALID.code()));

        assertThat(user.getMfaEnrolled()).isFalse();
        assertThat(user.getMfaSecretEncrypted()).isNull();
        verify(recoveryCodeRepository, never()).saveAll(any());
    }

    @Test
    @DisplayName("Should require setup to be started before confirming")
    void shouldRequireSetupBeforeConfirm() {
        String sessionId = startSession();

        assertThatThrownBy(() -> service.confirmMfaSetup(USER_ID, sessionId, "123456"))
                .isInstanceOfSatisfying(AppException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo(AuthErrorCode.MFA_SETUP_NOT_STARTED.code()));
    }

    @Test
    @DisplayName("Should refuse setup for an already enrolled account")
    void shouldRefuseSetupWhenAlreadyEnrolled() {
        enroll("JBSWY3DPEHPK3PXP");
        String sessionId = startSession();

        assertThatThrownBy(() -> service.beginMfaSetup(USER_ID, sessionId))
                .isInstanceOfSatisfying(AppException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo(AuthErrorCode.MFA_ALREADY_ENROLLED.code()));
    }

    // ---------------- verification ----------------

    @Test
    @DisplayName("Should issue the session for a valid TOTP code without returning recovery codes")
    void shouldVerifyValidTotp() {
        String secret = enroll(TotpUtil.generateSecret());
        String sessionId = startSession();

        IssuedTokens tokens = service.verifyMfa(USER_ID, sessionId,
                TotpUtil.generateCode(secret, clock.instant().getEpochSecond()));

        assertThat(tokens.body().accessToken()).isEqualTo("access-token");
        assertThat(tokens.body().recoveryCodes()).isNull();
        verify(audit).record(USER_ID, AuditConstants.ACTION_LOGIN,
                AuditConstants.ENTITY_MFA_TOTP, AuditConstants.OUTCOME_SUCCESS);
    }

    @Test
    @DisplayName("Should drop the pending session after 3 wrong codes")
    void shouldDropSessionAfterThreeWrongCodes() {
        enroll(TotpUtil.generateSecret());
        String sessionId = startSession();

        for (int i = 1; i <= 2; i++) {
            assertThatThrownBy(() -> service.verifyMfa(USER_ID, sessionId, "000000"))
                    .isInstanceOfSatisfying(AppException.class,
                            ex -> assertThat(ex.getCode()).isEqualTo(AuthErrorCode.MFA_CODE_INVALID.code()));
        }
        assertThatThrownBy(() -> service.verifyMfa(USER_ID, sessionId, "000000"))
                .isInstanceOfSatisfying(AppException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo(AuthErrorCode.MFA_ATTEMPTS_EXCEEDED.code()));
        assertThatThrownBy(() -> service.verifyMfa(USER_ID, sessionId, "000000"))
                .isInstanceOfSatisfying(AppException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo(AuthErrorCode.MFA_SESSION_INVALID.code()));
        verify(sessionRepository, never()).save(any());
    }

    @Test
    @DisplayName("Should not accept a pending session that belongs to another user")
    void shouldRejectForeignSession() {
        enroll(TotpUtil.generateSecret());
        String sessionId = startSession();

        assertThatThrownBy(() -> service.verifyMfa("usr_other", sessionId, "123456"))
                .isInstanceOfSatisfying(AppException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo(AuthErrorCode.MFA_SESSION_INVALID.code()));
    }

    // ---------------- recovery codes ----------------

    @Test
    @DisplayName("Should consume a recovery code, decrement the counter and notify the owner")
    void shouldConsumeRecoveryCode() {
        enroll(TotpUtil.generateSecret());
        user.setRecoveryCodeRemaining(8);
        String sessionId = startSession();
        MfaRecoveryCode stored = MfaRecoveryCode.builder()
                .recoveryCodeId("mrc_1").user(user).codeHash(SecretTokenUtil.sha256Hex("ABCDE23456")).build();
        when(recoveryCodeRepository.findByUser_UserIdAndCodeHashAndIsUsedFalse(
                USER_ID, SecretTokenUtil.sha256Hex("ABCDE23456"))).thenReturn(Optional.of(stored));

        IssuedTokens tokens = service.verifyRecoveryCode(USER_ID, sessionId, " abcde23456 ");

        assertThat(tokens.body().accessToken()).isEqualTo("access-token");
        assertThat(stored.getIsUsed()).isTrue();
        assertThat(stored.getUsedAt()).isEqualTo(clock.instant());
        assertThat(user.getRecoveryCodeRemaining()).isEqualTo(7);
        verify(notifier).notifyRecoveryCodeUsed(USER_ID);
    }

    @Test
    @DisplayName("Should reject an unknown or already-used recovery code")
    void shouldRejectInvalidRecoveryCode() {
        enroll(TotpUtil.generateSecret());
        String sessionId = startSession();
        when(recoveryCodeRepository.findByUser_UserIdAndCodeHashAndIsUsedFalse(anyString(), anyString()))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.verifyRecoveryCode(USER_ID, sessionId, "ZZZZZ99999"))
                .isInstanceOfSatisfying(AppException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo(AuthErrorCode.RECOVERY_CODE_INVALID.code()));
        verify(notifier, never()).notifyRecoveryCodeUsed(anyString());
    }

    // ---------------- helpers ----------------

    private String enroll(String secret) {
        user.setMfaEnrolled(true);
        user.setMfaSecretEncrypted(cipher.encrypt(secret));
        return secret;
    }

    /** Runs the password step and returns the id of the MFA-pending session it created. */
    private String startSession() {
        service.login(new LoginRequest(USERNAME, "Password@123"));
        ArgumentCaptor<String> sessionId = ArgumentCaptor.forClass(String.class);
        verify(jwtTokenService, org.mockito.Mockito.atLeastOnce())
                .issueMfaPendingToken(eq(USER_ID), sessionId.capture());
        return sessionId.getValue();
    }
}
