package com.hpms.service.auth.impl;

import com.hpms.constant.AuditConstants;
import com.hpms.constant.AuthConstants;
import com.hpms.dto.response.auth.RecoveryCodeStatusResponse;
import com.hpms.dto.response.auth.RecoveryCodesResponse;
import com.hpms.enums.LoginAudience;
import com.hpms.entity.auth.MfaRecoveryCode;
import com.hpms.entity.auth.UserAccount;
import com.hpms.exception.AppException;
import com.hpms.exception.AuthErrorCode;
import com.hpms.exception.SystemErrorCode;
import com.hpms.repository.auth.MfaRecoveryCodeRepository;
import com.hpms.repository.auth.UserAccountRepository;
import com.hpms.service.auth.MfaRecoveryCodeService;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.service.security.lockout.LoginAttemptTracker;
import com.hpms.service.security.notification.SecurityNotifier;
import com.hpms.util.AesGcmCipher;
import com.hpms.util.AuditJson;
import com.hpms.util.SecretTokenUtil;
import com.hpms.util.TotpUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

@Service
public class MfaRecoveryCodeServiceImpl implements MfaRecoveryCodeService {

    private static final Logger log = LoggerFactory.getLogger(MfaRecoveryCodeServiceImpl.class);

    private final UserAccountRepository userRepository;
    private final MfaRecoveryCodeRepository recoveryCodeRepository;
    private final PasswordEncoder passwordEncoder;
    private final LoginAttemptTracker loginAttempts;
    private final AesGcmCipher mfaCipher;
    private final AccountAuditRecorder audit;
    private final SecurityNotifier notifier;
    private final Clock clock;

    public MfaRecoveryCodeServiceImpl(UserAccountRepository userRepository,
                                      MfaRecoveryCodeRepository recoveryCodeRepository,
                                      PasswordEncoder passwordEncoder,
                                      LoginAttemptTracker loginAttempts,
                                      AesGcmCipher mfaCipher,
                                      AccountAuditRecorder audit,
                                      SecurityNotifier notifier,
                                      Clock clock) {
        this.userRepository = userRepository;
        this.recoveryCodeRepository = recoveryCodeRepository;
        this.passwordEncoder = passwordEncoder;
        this.loginAttempts = loginAttempts;
        this.mfaCipher = mfaCipher;
        this.audit = audit;
        this.notifier = notifier;
        this.clock = clock;
    }

    @Override
    @Transactional
    public RecoveryCodesResponse regenerate(String userId, String currentPassword, String totpCode,
                                            String recoveryCode) {
        // Row lock: two regenerations of the same user queue up instead of both leaving a full set behind.
        UserAccount user = userRepository.findByIdForUpdate(userId)
                .orElseThrow(() -> new AppException(SystemErrorCode.UNAUTHORIZED));
        if (!Boolean.TRUE.equals(user.getIsActive())) {
            throw new AppException(AuthErrorCode.ACCOUNT_DISABLED);
        }
        if (!Boolean.TRUE.equals(user.getMfaEnrolled()) || user.getMfaSecretEncrypted() == null) {
            throw new AppException(AuthErrorCode.MFA_NOT_ENROLLED);
        }
        // Someone holding a stolen access token must not be able to guess the password or the code at will.
        // The budget is shared with logging in and changing the password, so it is not multiplied per endpoint.
        if (loginAttempts.isLocked(userId)) {
            throw new AppException(AuthErrorCode.ACCOUNT_LOCKED);
        }

        // Both proofs are always checked, so the refusal never tells which of them was wrong.
        boolean usingTotp = totpCode != null;
        boolean passwordOk = passwordEncoder.matches(currentPassword, user.getPasswordHash());
        boolean secondFactorOk = usingTotp ? isValidTotp(user, totpCode) : isUnusedRecoveryCode(userId, recoveryCode);
        if (!passwordOk || !secondFactorOk) {
            throw refuse(user);
        }

        // Atomic replacement: if anything below fails, the whole transaction rolls back and the old codes stay.
        recoveryCodeRepository.deleteByUser_UserId(userId);
        recoveryCodeRepository.flush();

        List<String> codes = SecretTokenUtil.generateRecoveryCodes(
                AuthConstants.RECOVERY_CODE_COUNT, AuthConstants.RECOVERY_CODE_LENGTH);
        recoveryCodeRepository.saveAll(codes.stream()
                .map(plain -> MfaRecoveryCode.builder()
                        .recoveryCodeId("mrc_" + UUID.randomUUID())
                        .user(user)
                        .codeHash(SecretTokenUtil.sha256Hex(plain))
                        .build())
                .toList());
        user.setRecoveryCodeRemaining(codes.size());
        userRepository.save(user);

        loginAttempts.reset(userId);
        audit.record(userId, AuditConstants.ACTION_UPDATE, AuditConstants.ENTITY_RECOVERY_CODES, userId,
                AuditJson.object()
                        .put("action", "regenerateRecoveryCodes")
                        .put("method", usingTotp ? "totp" : "recoveryCode")
                        .build());
        notifier.notifyRecoveryCodesRegenerated(userId);
        log.info("Recovery codes regenerated for user ID: {}", userId);
        return new RecoveryCodesResponse(codes);
    }

    @Override
    @Transactional(readOnly = true)
    public RecoveryCodeStatusResponse status(String userId) {
        UserAccount user = userRepository.findById(userId)
                .orElseThrow(() -> new AppException(SystemErrorCode.UNAUTHORIZED));
        if (!Boolean.TRUE.equals(user.getIsActive())) {
            throw new AppException(AuthErrorCode.ACCOUNT_DISABLED);
        }
        boolean enrolled = Boolean.TRUE.equals(user.getMfaEnrolled());
        // The codes are the truth; the counter kept on the account is only a copy.
        long remaining = enrolled ? recoveryCodeRepository.countByUser_UserIdAndIsUsedFalse(userId) : 0;
        return new RecoveryCodeStatusResponse(remaining, AuthConstants.RECOVERY_CODE_COUNT, enrolled);
    }

    private boolean isValidTotp(UserAccount user, String code) {
        String secret = mfaCipher.decrypt(user.getMfaSecretEncrypted());
        return TotpUtil.verify(secret, code, clock.instant().getEpochSecond());
    }

    private boolean isUnusedRecoveryCode(String userId, String recoveryCode) {
        String hash = SecretTokenUtil.sha256Hex(SecretTokenUtil.normalizeRecoveryCode(recoveryCode));
        return recoveryCodeRepository.findByUser_UserIdAndCodeHashAndIsUsedFalse(userId, hash).isPresent();
    }

    /** Counts the failure, records the refusal (kept even though this transaction rolls back) and answers. */
    private AppException refuse(UserAccount user) {
        String userId = user.getUserId();
        boolean nowLocked = loginAttempts.recordFailure(userId,
                LoginAudience.ofRole(user.getRole()).maxFailedAttempts());
        audit.recordRefusal(userId, AuditConstants.ACTION_UPDATE, AuditConstants.ENTITY_RECOVERY_CODES, userId,
                AuditJson.object()
                        .put("action", "regenerateRecoveryCodes")
                        .put("reason", "STEP_UP_FAILED")
                        .build());
        log.warn("Step-up failed while regenerating recovery codes for user ID: {}", userId);
        return new AppException(nowLocked ? AuthErrorCode.ACCOUNT_LOCKED : AuthErrorCode.INVALID_CREDENTIALS);
    }
}
