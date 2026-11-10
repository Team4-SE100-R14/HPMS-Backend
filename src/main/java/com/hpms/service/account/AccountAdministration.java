package com.hpms.service.account;

import com.hpms.constant.AccountConstants;
import com.hpms.constant.AuditConstants;
import com.hpms.entity.auth.UserAccount;
import com.hpms.exception.AccountErrorCode;
import com.hpms.exception.AppException;
import com.hpms.repository.auth.MfaRecoveryCodeRepository;
import com.hpms.repository.auth.UserAccountRepository;
import com.hpms.service.auth.SessionService;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.service.security.lockout.LoginAttemptTracker;
import com.hpms.service.security.password.TemporaryPasswordGenerator;
import com.hpms.util.AuditJson;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * What an administrator can do to any login account, whoever it belongs to (staff or patient): lock and unlock
 * it, give it a new temporary password, and make the user enrol MFA again. The callers find the account; this
 * class changes it, ends its sessions where needed and writes the audit entry in the same transaction.
 *
 * <p>{@code auditEntity} and {@code targetId} say what the audit entry is about (for example
 * {@code staff_account} and the staff code).
 */
@Service
public class AccountAdministration {

    private static final Logger log = LoggerFactory.getLogger(AccountAdministration.class);

    private final UserAccountRepository userRepository;
    private final MfaRecoveryCodeRepository recoveryCodeRepository;
    private final PasswordEncoder passwordEncoder;
    private final TemporaryPasswordGenerator passwordGenerator;
    private final SessionService sessionService;
    private final LoginAttemptTracker loginAttempts;
    private final AccountAuditRecorder audit;

    public AccountAdministration(UserAccountRepository userRepository,
                                 MfaRecoveryCodeRepository recoveryCodeRepository,
                                 PasswordEncoder passwordEncoder,
                                 TemporaryPasswordGenerator passwordGenerator,
                                 SessionService sessionService,
                                 LoginAttemptTracker loginAttempts,
                                 AccountAuditRecorder audit) {
        this.userRepository = userRepository;
        this.recoveryCodeRepository = recoveryCodeRepository;
        this.passwordEncoder = passwordEncoder;
        this.passwordGenerator = passwordGenerator;
        this.sessionService = sessionService;
        this.loginAttempts = loginAttempts;
        this.audit = audit;
    }

    /** Disables the login and ends all of its sessions. The account is kept, never deleted. */
    @Transactional
    public void lock(UserAccount account, String auditEntity, String targetId, String reason, String actorUserId) {
        refuseSelf(account, actorUserId, AuditConstants.ACTION_LOCK, auditEntity, targetId,
                "Quản trị viên không được tự khoá tài khoản của chính mình.");
        if (!Boolean.TRUE.equals(account.getIsActive())) {
            throw new AppException(AccountErrorCode.ACCOUNT_ALREADY_LOCKED);
        }

        account.setIsActive(false);
        userRepository.save(account);
        sessionService.endAllSessions(account.getUserId());
        audit.record(actorUserId, AuditConstants.ACTION_LOCK, auditEntity, targetId,
                AuditJson.object().put("reason", reason.strip()).build());
        log.info("Account {} locked by user ID: {}", targetId, actorUserId);
    }

    @Transactional
    public void unlock(UserAccount account, String auditEntity, String targetId, String actorUserId) {
        if (Boolean.TRUE.equals(account.getIsActive())) {
            throw new AppException(AccountErrorCode.ACCOUNT_NOT_LOCKED);
        }

        account.setIsActive(true);
        userRepository.save(account);
        loginAttempts.reset(account.getUserId());
        audit.record(actorUserId, AuditConstants.ACTION_UPDATE, auditEntity, targetId,
                AuditJson.object().put("action", "unlock").build());
        log.info("Account {} unlocked by user ID: {}", targetId, actorUserId);
    }

    /**
     * Replaces the password with a new temporary one, forces a change at next login and ends all sessions. It
     * also lifts the temporary lockout caused by failed sign-ins: someone who forgot their password has
     * usually just failed several times, and would otherwise be turned away even with the new password.
     */
    @Transactional
    public String resetPassword(UserAccount account, String auditEntity, String targetId, String actorUserId) {
        refuseSelf(account, actorUserId, AuditConstants.ACTION_UPDATE, auditEntity, targetId,
                "Quản trị viên không được tự đặt lại mật khẩu của chính mình. Hãy dùng chức năng đổi mật khẩu.");

        String temporaryPassword = passwordGenerator.generate();
        account.setPasswordHash(passwordEncoder.encode(temporaryPassword));
        account.setMustChangePassword(true);
        userRepository.save(account);
        loginAttempts.reset(account.getUserId());
        sessionService.endAllSessions(account.getUserId());
        audit.record(actorUserId, AuditConstants.ACTION_UPDATE, auditEntity, targetId,
                AuditJson.object().put("action", "resetPassword").build());
        log.info("Password of account {} reset by user ID: {}", targetId, actorUserId);
        return temporaryPassword;
    }

    /** Removes the MFA secret and recovery codes so the user enrols again, and ends all sessions. */
    @Transactional
    public void resetMfa(UserAccount account, String auditEntity, String targetId, String reason,
                         String actorUserId) {
        refuseSelf(account, actorUserId, AuditConstants.ACTION_RESET_MFA, auditEntity, targetId,
                "Quy tắc an ninh: Quản trị viên không được phép tự đặt lại xác thực 2 bước cho chính mình. "
                        + "Thao tác này phải do một Quản trị viên khác thực hiện.");
        String justification = reason.strip();
        if (justification.length() < AccountConstants.MIN_MFA_RESET_REASON_LENGTH) {
            throw new AppException(AccountErrorCode.REASON_TOO_SHORT);
        }

        account.setMfaEnrolled(false);
        account.setMfaSecretEncrypted(null);
        account.setRecoveryCodeRemaining(0);
        userRepository.save(account);
        recoveryCodeRepository.deleteByUser_UserId(account.getUserId());
        sessionService.endAllSessions(account.getUserId());
        audit.record(actorUserId, AuditConstants.ACTION_RESET_MFA, auditEntity, targetId,
                AuditJson.object().put("reason", justification).build());
        log.info("MFA of account {} reset by user ID: {}", targetId, actorUserId);
    }

    /** An administrator may not use these actions on their own account; the attempt is recorded. */
    private void refuseSelf(UserAccount target, String actorUserId, String action, String auditEntity,
                            String targetId, String message) {
        if (target.getUserId().equals(actorUserId)) {
            audit.recordRefusal(actorUserId, action, auditEntity, targetId,
                    AuditJson.object().put("reason", "SELF_MANAGEMENT").build());
            throw new AppException(AccountErrorCode.SELF_MANAGEMENT_FORBIDDEN, message);
        }
    }
}
