package com.hpms.service.auth.impl;

import com.hpms.dto.response.auth.RecoveryCodeStatusResponse;
import com.hpms.dto.response.auth.RecoveryCodesResponse;
import com.hpms.entity.auth.MfaRecoveryCode;
import com.hpms.entity.auth.UserAccount;
import com.hpms.exception.AppException;
import com.hpms.repository.auth.MfaRecoveryCodeRepository;
import com.hpms.repository.auth.UserAccountRepository;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.service.security.lockout.LoginAttemptTracker;
import com.hpms.service.security.notification.SecurityNotifier;
import com.hpms.support.MutableClock;
import com.hpms.util.AesGcmCipher;
import com.hpms.util.SecretTokenUtil;
import com.hpms.util.TotpUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class MfaRecoveryCodeServiceImplTest {

    private static final String USER_ID = "usr_doctor_001";
    private static final String ENTITY = "auth.mfa.recovery-codes";

    @Mock private UserAccountRepository userRepository;
    @Mock private MfaRecoveryCodeRepository recoveryCodes;
    @Mock private PasswordEncoder passwordEncoder;
    @Mock private AccountAuditRecorder audit;
    @Mock private SecurityNotifier notifier;

    private MutableClock clock;
    private AesGcmCipher cipher;
    private String secret;
    private UserAccount user;
    private MfaRecoveryCodeServiceImpl service;

    @BeforeEach
    void setUp() {
        clock = new MutableClock(Instant.parse("2026-11-04T08:00:00Z"));
        cipher = new AesGcmCipher(new byte[32]);
        secret = TotpUtil.generateSecret();
        user = UserAccount.builder()
                .userId(USER_ID)
                .username("doctor_john")
                .passwordHash("stored-hash")
                .role("DOCTOR")
                .mfaEnrolled(true)
                .mfaSecretEncrypted(cipher.encrypt(secret))
                .recoveryCodeRemaining(3)
                .build();
        when(userRepository.findByIdForUpdate(USER_ID)).thenReturn(Optional.of(user));
        when(passwordEncoder.matches(anyString(), eq("stored-hash")))
                .thenAnswer(invocation -> "Password@123".equals(invocation.getArgument(0)));
        service = new MfaRecoveryCodeServiceImpl(userRepository, recoveryCodes, passwordEncoder,
                new LoginAttemptTracker(clock), cipher, audit, notifier, clock);
    }

    private String freshCode() {
        return TotpUtil.generateCode(secret, clock.instant().getEpochSecond());
    }

    private static void assertRefusedWith(Runnable call, String code) {
        assertThatThrownBy(call::run)
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo(code));
    }

    private void assertNothingChanged() {
        verify(recoveryCodes, never()).deleteByUser_UserId(anyString());
        verify(recoveryCodes, never()).saveAll(any());
        verify(notifier, never()).notifyRecoveryCodesRegenerated(anyString());
        assertThat(user.getRecoveryCodeRemaining()).isEqualTo(3);
    }

    // ---------------- success ----------------

    @Test
    @DisplayName("Should replace every code with 8 new ones when the password and a fresh TOTP are right")
    void regeneratesWithTotp() {
        RecoveryCodesResponse response = service.regenerate(USER_ID, "Password@123", freshCode(), null);

        assertThat(response.recoveryCodes()).hasSize(8).allMatch(code -> code.matches("[A-Z2-9]{10}"));
        assertThat(response.recoveryCodes()).doesNotHaveDuplicates();

        InOrder order = inOrder(recoveryCodes);
        order.verify(recoveryCodes).deleteByUser_UserId(USER_ID);
        order.verify(recoveryCodes).flush();
        order.verify(recoveryCodes).saveAll(any());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<MfaRecoveryCode>> saved = ArgumentCaptor.forClass(List.class);
        verify(recoveryCodes).saveAll(saved.capture());
        assertThat(saved.getValue()).hasSize(8)
                .allSatisfy(code -> {
                    assertThat(code.getUser()).isSameAs(user);
                    assertThat(code.getIsUsed()).isFalse();
                })
                .extracting(MfaRecoveryCode::getCodeHash)
                .containsExactlyInAnyOrderElementsOf(
                        response.recoveryCodes().stream().map(SecretTokenUtil::sha256Hex).toList());
        assertThat(user.getRecoveryCodeRemaining()).isEqualTo(8);
        verify(userRepository).save(user);
        verify(audit).record(eq(USER_ID), eq("UPDATE"), eq(ENTITY), eq(USER_ID), contains("totp"));
        verify(notifier).notifyRecoveryCodesRegenerated(USER_ID);
    }

    @Test
    @DisplayName("Should accept an unused recovery code in place of the TOTP")
    void regeneratesWithRecoveryCode() {
        when(recoveryCodes.findByUser_UserIdAndCodeHashAndIsUsedFalse(
                USER_ID, SecretTokenUtil.sha256Hex("OLDCODE234"))).thenReturn(Optional.of(new MfaRecoveryCode()));

        RecoveryCodesResponse response = service.regenerate(USER_ID, "Password@123", null, " oldcode234 ");

        assertThat(response.recoveryCodes()).hasSize(8);
        verify(recoveryCodes).deleteByUser_UserId(USER_ID);
        verify(audit).record(eq(USER_ID), eq("UPDATE"), eq(ENTITY), eq(USER_ID), contains("recoveryCode"));
    }

    @Test
    @DisplayName("Should hash only what it returns, never keep the plain codes")
    void storesOnlyHashes() {
        RecoveryCodesResponse response = service.regenerate(USER_ID, "Password@123", freshCode(), null);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<MfaRecoveryCode>> saved = ArgumentCaptor.forClass(List.class);
        verify(recoveryCodes).saveAll(saved.capture());
        assertThat(saved.getValue()).extracting(MfaRecoveryCode::getCodeHash)
                .doesNotContainAnyElementsOf(response.recoveryCodes())
                .allMatch(hash -> hash.matches("[0-9a-f]{64}"));
    }

    // ---------------- refusals ----------------

    @Test
    @DisplayName("Should refuse a wrong password and leave the existing codes alone")
    void wrongPasswordIsRefused() {
        assertRefusedWith(() -> service.regenerate(USER_ID, "Wrong@123", freshCode(), null), "AUTH_001");

        assertNothingChanged();
        verify(audit).recordRefusal(eq(USER_ID), eq("UPDATE"), eq(ENTITY), eq(USER_ID), anyString());
    }

    @Test
    @DisplayName("Should refuse a wrong TOTP and leave the existing codes alone")
    void wrongTotpIsRefused() {
        assertRefusedWith(() -> service.regenerate(USER_ID, "Password@123", "000000", null), "AUTH_001");

        assertNothingChanged();
        verify(audit).recordRefusal(eq(USER_ID), eq("UPDATE"), eq(ENTITY), eq(USER_ID), anyString());
    }

    @Test
    @DisplayName("Should refuse a recovery code that is unknown or already used")
    void unknownRecoveryCodeIsRefused() {
        when(recoveryCodes.findByUser_UserIdAndCodeHashAndIsUsedFalse(anyString(), anyString()))
                .thenReturn(Optional.empty());

        assertRefusedWith(() -> service.regenerate(USER_ID, "Password@123", null, "ZZZZZ99999"), "AUTH_001");

        assertNothingChanged();
    }

    @Test
    @DisplayName("Should give the same refusal whichever proof is wrong, so it never says which")
    void sameRefusalForEveryMismatch() {
        String[] codes = new String[3];
        Runnable wrongPassword = () -> service.regenerate(USER_ID, "Wrong@123", freshCode(), null);
        Runnable wrongCode = () -> service.regenerate(USER_ID, "Password@123", "000000", null);
        Runnable bothWrong = () -> service.regenerate(USER_ID, "Wrong@123", "000000", null);
        int i = 0;
        for (Runnable call : List.of(wrongPassword, wrongCode, bothWrong)) {
            try {
                call.run();
            } catch (AppException e) {
                codes[i] = e.getCode() + "|" + e.getMessage();
            }
            i++;
        }

        assertThat(codes[0]).isNotNull().isEqualTo(codes[1]).isEqualTo(codes[2]);
    }

    @Test
    @DisplayName("Should check the password even when the second factor is wrong, so timing does not tell either")
    void alwaysChecksBothProofs() {
        assertRefusedWith(() -> service.regenerate(USER_ID, "Password@123", "000000", null), "AUTH_001");

        verify(passwordEncoder).matches("Password@123", "stored-hash");
    }

    @Test
    @DisplayName("Should lock a staff account on the 5th failure, share the budget with login, and refuse even correct proofs after")
    void locksAfterFiveFailures() {
        for (int i = 1; i <= 4; i++) {
            assertRefusedWith(() -> service.regenerate(USER_ID, "Wrong@123", "000000", null), "AUTH_001");
        }
        assertRefusedWith(() -> service.regenerate(USER_ID, "Wrong@123", "000000", null), "AUTH_002");

        assertRefusedWith(() -> service.regenerate(USER_ID, "Password@123", freshCode(), null), "AUTH_002");
        verify(passwordEncoder, times(5)).matches(anyString(), anyString());
        assertNothingChanged();
    }

    @Test
    @DisplayName("Should forget earlier failures after a success")
    void successClearsTheFailureCount() {
        for (int i = 1; i <= 4; i++) {
            assertRefusedWith(() -> service.regenerate(USER_ID, "Wrong@123", "000000", null), "AUTH_001");
        }
        service.regenerate(USER_ID, "Password@123", freshCode(), null);

        // the count restarted: four more failures still do not lock
        for (int i = 1; i <= 4; i++) {
            assertRefusedWith(() -> service.regenerate(USER_ID, "Wrong@123", "000000", null), "AUTH_001");
        }
    }

    @Test
    @DisplayName("Should refuse an account that has not set up MFA, a disabled one and an unknown one")
    void refusesAccountsThatCannotRegenerate() {
        user.setMfaEnrolled(false);
        assertRefusedWith(() -> service.regenerate(USER_ID, "Password@123", freshCode(), null), "AUTH_008");

        user.setMfaEnrolled(true);
        user.setIsActive(false);
        assertRefusedWith(() -> service.regenerate(USER_ID, "Password@123", freshCode(), null), "AUTH_003");

        assertRefusedWith(() -> service.regenerate("usr_ghost", "Password@123", "123456", null), "SYS_008");
        assertNothingChanged();
    }

    // ---------------- atomicity ----------------

    @Test
    @DisplayName("Should run in one transaction so a failure while saving the new codes keeps the old ones")
    void isTransactional() throws NoSuchMethodException {
        assertThat(MfaRecoveryCodeServiceImpl.class
                .getMethod("regenerate", String.class, String.class, String.class, String.class)
                .isAnnotationPresent(Transactional.class)).isTrue();
    }

    @Test
    @DisplayName("Status should count the unused codes themselves, not the copy kept on the account")
    void statusCountsUnusedCodes() {
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user));
        when(recoveryCodes.countByUser_UserIdAndIsUsedFalse(USER_ID)).thenReturn(5L);

        RecoveryCodeStatusResponse status = service.status(USER_ID);

        assertThat(status).isEqualTo(new RecoveryCodeStatusResponse(5, 8, true));
    }

    @Test
    @DisplayName("Status of an account without an authenticator should be zero codes and MFA off")
    void statusWithoutMfa() {
        user.setMfaEnrolled(false);
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user));

        assertThat(service.status(USER_ID)).isEqualTo(new RecoveryCodeStatusResponse(0, 8, false));
        verify(recoveryCodes, never()).countByUser_UserIdAndIsUsedFalse(anyString());
    }

    @Test
    @DisplayName("Status should refuse an unknown account with 401 and a disabled one with 403")
    void statusOfUnknownOrDisabledAccount() {
        when(userRepository.findById(USER_ID)).thenReturn(Optional.empty());
        assertRefusedWith(() -> service.status(USER_ID), "SYS_008");

        user.setIsActive(false);
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user));
        assertRefusedWith(() -> service.status(USER_ID), "AUTH_003");
    }
}
