package com.hpms.service.impl;

import com.hpms.entity.auth.UserAccount;
import com.hpms.exception.AppException;
import com.hpms.exception.AuthErrorCode;
import com.hpms.exception.SystemErrorCode;
import com.hpms.repository.UserAccountRepository;
import com.hpms.service.PasswordService;
import com.hpms.service.SessionService;
import com.hpms.service.security.AccountAuditRecorder;
import com.hpms.service.security.LoginAttemptTracker;
import com.hpms.util.AuditJson;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PasswordServiceImpl implements PasswordService {

    private static final Logger log = LoggerFactory.getLogger(PasswordServiceImpl.class);

    static final String ENTITY_PASSWORD_CHANGE = "auth.password.change";

    private final UserAccountRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final LoginAttemptTracker loginAttempts;
    private final SessionService sessionService;
    private final AccountAuditRecorder audit;

    public PasswordServiceImpl(UserAccountRepository userRepository,
                               PasswordEncoder passwordEncoder,
                               LoginAttemptTracker loginAttempts,
                               SessionService sessionService,
                               AccountAuditRecorder audit) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.loginAttempts = loginAttempts;
        this.sessionService = sessionService;
        this.audit = audit;
    }

    @Override
    @Transactional
    public void changePassword(String userId, String currentPassword, String newPassword) {
        UserAccount user = userRepository.findById(userId)
                .orElseThrow(() -> new AppException(SystemErrorCode.UNAUTHORIZED));
        if (!Boolean.TRUE.equals(user.getIsActive())) {
            throw new AppException(AuthErrorCode.ACCOUNT_DISABLED);
        }
        // Someone holding a stolen access token must not be able to guess the current password at will
        if (loginAttempts.isLocked(userId)) {
            throw new AppException(AuthErrorCode.ACCOUNT_LOCKED);
        }

        if (!passwordEncoder.matches(currentPassword, user.getPasswordHash())) {
            boolean nowLocked = loginAttempts.recordFailure(userId);
            audit.recordRefusal(userId, AccountAuditRecorder.ACTION_UPDATE, ENTITY_PASSWORD_CHANGE, userId,
                    AuditJson.object().put("reason", "CURRENT_PASSWORD_INCORRECT").build());
            log.warn("Wrong current password while changing the password of user ID: {}", userId);
            throw new AppException(nowLocked ? AuthErrorCode.ACCOUNT_LOCKED : AuthErrorCode.CURRENT_PASSWORD_INCORRECT);
        }
        if (passwordEncoder.matches(newPassword, user.getPasswordHash())) {
            throw new AppException(AuthErrorCode.NEW_PASSWORD_UNCHANGED);
        }

        user.setPasswordHash(passwordEncoder.encode(newPassword));
        user.setMustChangePassword(false);
        userRepository.save(user);
        loginAttempts.reset(userId);
        sessionService.endAllSessions(userId);
        audit.record(userId, AccountAuditRecorder.ACTION_UPDATE, ENTITY_PASSWORD_CHANGE, userId,
                AuditJson.object().put("action", "changePassword").build());
        log.info("Password changed by user ID: {}", userId);
    }
}
