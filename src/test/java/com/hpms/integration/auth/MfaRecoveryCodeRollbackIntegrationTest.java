package com.hpms.integration.auth;

import com.hpms.integration.AbstractIntegrationTest;
import com.hpms.entity.auth.MfaRecoveryCode;
import com.hpms.entity.auth.UserAccount;
import com.hpms.repository.auth.MfaRecoveryCodeRepository;
import com.hpms.repository.auth.UserAccountRepository;
import com.hpms.service.auth.MfaRecoveryCodeService;
import com.hpms.util.AesGcmCipher;
import com.hpms.util.SecretTokenUtil;
import com.hpms.util.TotpUtil;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyIterable;
import static org.mockito.Mockito.doThrow;

/** If saving the new codes fails, the old ones must survive: the delete is rolled back with it. */
class MfaRecoveryCodeRollbackIntegrationTest extends AbstractIntegrationTest {

    private static final String SEED_HASH = "$2a$10$p/pL5zuIfQxh81CgOjFDqO4rmzMHRZj.gHzWnofFITPvg8tYJ7Zo.";

    @Autowired private MfaRecoveryCodeService service;
    @Autowired private UserAccountRepository userRepository;
    @Autowired private AesGcmCipher mfaCipher;
    @MockitoSpyBean private MfaRecoveryCodeRepository recoveryCodeRepository;

    @Test
    @DisplayName("A failure while saving the new codes keeps the old codes and the old count")
    void oldCodesSurviveAFailedRegeneration() {
        String secret = TotpUtil.generateSecret();
        UserAccount user = userRepository.save(UserAccount.builder()
                .userId("usr_" + UUID.randomUUID()).username("regen_rollback").passwordHash(SEED_HASH)
                .role("DOCTOR").isActive(true).mfaEnrolled(true)
                .mfaSecretEncrypted(mfaCipher.encrypt(secret)).recoveryCodeRemaining(1).build());
        recoveryCodeRepository.save(MfaRecoveryCode.builder()
                .recoveryCodeId("mrc_" + UUID.randomUUID()).user(user)
                .codeHash(SecretTokenUtil.sha256Hex("ABCDE23456")).build());
        doThrow(new IllegalStateException("disk full")).when(recoveryCodeRepository).saveAll(anyIterable());

        String totp = TotpUtil.generateCode(secret, Instant.now().getEpochSecond());
        assertThatThrownBy(() -> service.regenerate(user.getUserId(), "Password@123", totp, null))
                .isInstanceOf(IllegalStateException.class);

        assertThat(recoveryCodeRepository.findByUser_UserIdAndCodeHashAndIsUsedFalse(
                user.getUserId(), SecretTokenUtil.sha256Hex("ABCDE23456"))).isPresent();
        assertThat(userRepository.findById(user.getUserId()).orElseThrow().getRecoveryCodeRemaining()).isEqualTo(1);
    }
}
