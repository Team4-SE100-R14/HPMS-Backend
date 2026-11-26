package com.hpms.service.auth.impl;

import com.hpms.constant.AuditConstants;
import com.hpms.constant.AuthConstants;
import com.hpms.dto.request.auth.LoginRequest;
import com.hpms.dto.response.auth.LoginResponse;
import com.hpms.dto.response.auth.MfaSetupResponse;
import com.hpms.entity.auth.MfaRecoveryCode;
import com.hpms.entity.auth.UserAccount;
import com.hpms.enums.LoginAudience;
import com.hpms.enums.MfaStep;
import com.hpms.exception.AppException;
import com.hpms.exception.AuthErrorCode;
import com.hpms.repository.auth.MedicalStaffRepository;
import com.hpms.repository.auth.MfaRecoveryCodeRepository;
import com.hpms.repository.auth.UserAccountRepository;
import com.hpms.repository.patient.PatientRepository;
import com.hpms.service.auth.AuthService;
import com.hpms.service.auth.IssuedTokens;
import com.hpms.service.security.audit.AuthAuditRecorder;
import com.hpms.service.security.lockout.LoginAttemptTracker;
import com.hpms.service.security.mfa.MfaSessionStore.PendingMfa;
import com.hpms.service.security.mfa.MfaSessionStore;
import com.hpms.service.security.notification.SecurityNotifier;
import com.hpms.service.security.token.JwtTokenService;
import com.hpms.service.security.token.SessionTokenIssuer;
import com.hpms.util.AesGcmCipher;
import com.hpms.util.SecretTokenUtil;
import com.hpms.util.TotpUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
public class AuthServiceImpl implements AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthServiceImpl.class);

    private final UserAccountRepository userRepository;
    private final MedicalStaffRepository medicalStaffRepository;
    private final PatientRepository patientRepository;
    private final SessionTokenIssuer sessionTokenIssuer;
    private final MfaRecoveryCodeRepository recoveryCodeRepository;
    private final PasswordEncoder passwordEncoder;
    private final LoginAttemptTracker loginAttempts;
    private final MfaSessionStore mfaSessions;
    private final JwtTokenService jwtTokenService;
    private final AesGcmCipher mfaCipher;
    private final AuthAuditRecorder audit;
    private final SecurityNotifier notifier;
    private final Clock clock;

    /**
     * Verified against when the username is unknown, so timing does not reveal
     * account existence.
     */
    private final String dummyPasswordHash;

    public AuthServiceImpl(UserAccountRepository userRepository,
            MedicalStaffRepository medicalStaffRepository,
            PatientRepository patientRepository,
            SessionTokenIssuer sessionTokenIssuer,
            MfaRecoveryCodeRepository recoveryCodeRepository,
            PasswordEncoder passwordEncoder,
            LoginAttemptTracker loginAttempts,
            MfaSessionStore mfaSessions,
            JwtTokenService jwtTokenService,
            AesGcmCipher mfaCipher,
            AuthAuditRecorder audit,
            SecurityNotifier notifier,
            Clock clock) {
        this.userRepository = userRepository;
        this.medicalStaffRepository = medicalStaffRepository;
        this.patientRepository = patientRepository;
        this.sessionTokenIssuer = sessionTokenIssuer;
        this.recoveryCodeRepository = recoveryCodeRepository;
        this.passwordEncoder = passwordEncoder;
        this.loginAttempts = loginAttempts;
        this.mfaSessions = mfaSessions;
        this.jwtTokenService = jwtTokenService;
        this.mfaCipher = mfaCipher;
        this.audit = audit;
        this.notifier = notifier;
        this.clock = clock;
        this.dummyPasswordHash = passwordEncoder.encode(UUID.randomUUID().toString());
    }

    // Step 1: password

    @Override
    @Transactional(readOnly = true)
    public LoginResponse login(LoginAudience audience, LoginRequest request) {
        String identifier = request.identifier().trim();
        Optional<UserAccount> found = resolveAccount(identifier);

        // Lockout follows the account, not the identifier typed, so alternating between
        // username,
        // staff code and patient code cannot multiply the allowed attempts.
        String attemptKey = found.map(UserAccount::getUserId).orElse("unknown:" + identifier);
        if (loginAttempts.isLocked(attemptKey)) {
            throw new AppException(AuthErrorCode.ACCOUNT_LOCKED);
        }

        String hashToCheck = found.map(UserAccount::getPasswordHash).orElse(dummyPasswordHash);
        boolean passwordMatches = passwordEncoder.matches(request.password(), hashToCheck);

        if (found.isEmpty() || !passwordMatches) {
            throw failedPassword(attemptKey, found.orElse(null), audience);
        }

        UserAccount user = found.get();
        // the password is right but the account belongs to the other group: refused as a wrong password is, before
        // anything else about the account (such as it being disabled) is told
        if (!audience.accepts(user.getRole())) {
            throw failedPassword(attemptKey, user, audience);
        }
        if (!Boolean.TRUE.equals(user.getIsActive())) {
            audit.record(user.getUserId(), AuditConstants.ACTION_LOGIN,
                    AuditConstants.ENTITY_PASSWORD, AuditConstants.OUTCOME_FAILURE);
            throw new AppException(AuthErrorCode.ACCOUNT_DISABLED);
        }

        loginAttempts.reset(attemptKey);

        String sessionId = UUID.randomUUID().toString();
        Instant expiresAt = mfaSessions.create(sessionId, user.getUserId());
        String token = jwtTokenService.issueMfaPendingToken(user.getUserId(), sessionId);
        MfaStep nextStep = isEnrolled(user) ? MfaStep.MFA_VERIFY : MfaStep.MFA_SETUP;

        log.info("Password verified for user ID: {}, next step: {}", user.getUserId(), nextStep);
        return new LoginResponse(nextStep, token, secondsUntil(expiresAt));
    }

    /**
     * Matches the identifier against usernames first, then staff codes, then
     * patient codes.
     */
    private Optional<UserAccount> resolveAccount(String identifier) {
        Optional<UserAccount> byUsername = userRepository.findByUsername(identifier);
        if (byUsername.isPresent()) {
            return byUsername;
        }
        Optional<UserAccount> byStaffCode = medicalStaffRepository.findAccountByStaffId(identifier);
        if (byStaffCode.isPresent()) {
            return byStaffCode;
        }
        return patientRepository.findAccountByPatientId(identifier);
    }

    /**
     * Counts a failure. The number that locks follows the group of the account, never the route it was tried at, so
     * a patient's account cannot be given the larger allowance by trying it at the staff route; for an identifier
     * with no account the route is all there is to go by.
     */
    private AppException failedPassword(String attemptKey, UserAccount user, LoginAudience routeAudience) {
        LoginAudience group = user != null ? LoginAudience.ofRole(user.getRole()) : routeAudience;
        boolean nowLocked = loginAttempts.recordFailure(attemptKey, group.maxFailedAttempts());
        if (user != null) {
            audit.record(user.getUserId(), AuditConstants.ACTION_LOGIN,
                    AuditConstants.ENTITY_PASSWORD, AuditConstants.OUTCOME_FAILURE);
        }
        if (nowLocked) {
            if (user != null) {
                audit.record(user.getUserId(), AuditConstants.ACTION_AUTO_LOCK,
                        AuditConstants.ENTITY_PASSWORD, AuditConstants.OUTCOME_SUCCESS);
                log.warn("Account temporarily locked after repeated failed logins, user ID: {}", user.getUserId());
            } else {
                log.warn("Temporary lockout triggered for an unknown login identifier");
            }
            return new AppException(AuthErrorCode.ACCOUNT_LOCKED);
        }
        return new AppException(AuthErrorCode.INVALID_CREDENTIALS);
    }

    // Step 2a: first-time enrolment

    @Override
    @Transactional(readOnly = true)
    public MfaSetupResponse beginMfaSetup(String userId, String sessionId) {
        PendingMfa pending = requirePending(userId, sessionId);
        UserAccount user = requireActiveUser(userId);
        if (isEnrolled(user)) {
            throw new AppException(AuthErrorCode.MFA_ALREADY_ENROLLED);
        }

        String secret = TotpUtil.generateSecret();
        mfaSessions.savePendingSecret(sessionId, mfaCipher.encrypt(secret));
        String otpAuthUri = TotpUtil.buildOtpAuthUri(AuthConstants.TOTP_ISSUER, user.getUsername(), secret);
        return new MfaSetupResponse(secret, otpAuthUri, secondsUntil(pending.expiresAt()));
    }

    @Override
    @Transactional
    public IssuedTokens confirmMfaSetup(String userId, String sessionId, String code) {
        PendingMfa pending = requirePending(userId, sessionId);
        UserAccount user = requireActiveUser(userId);
        if (isEnrolled(user)) {
            throw new AppException(AuthErrorCode.MFA_ALREADY_ENROLLED);
        }
        if (pending.pendingSecretEncrypted() == null) {
            throw new AppException(AuthErrorCode.MFA_SETUP_NOT_STARTED);
        }

        int attempt = reserveMfaAttempt(sessionId);
        String secret = mfaCipher.decrypt(pending.pendingSecretEncrypted());
        if (!isValidTotp(secret, code)) {
            throw failedMfaAttempt(userId, sessionId, attempt,
                    AuditConstants.ENTITY_MFA_ENROLLMENT, AuthErrorCode.MFA_CODE_INVALID);
        }

        // Only now does the secret leave temporary storage and become part of the
        // account.
        user.setMfaSecretEncrypted(pending.pendingSecretEncrypted());
        user.setMfaEnrolled(true);

        List<String> recoveryCodes = SecretTokenUtil.generateRecoveryCodes(
                AuthConstants.RECOVERY_CODE_COUNT, AuthConstants.RECOVERY_CODE_LENGTH);
        recoveryCodeRepository.saveAll(recoveryCodes.stream()
                .map(plain -> MfaRecoveryCode.builder()
                        .recoveryCodeId("mrc_" + UUID.randomUUID())
                        .user(user)
                        .codeHash(SecretTokenUtil.sha256Hex(plain))
                        .build())
                .toList());
        user.setRecoveryCodeRemaining(recoveryCodes.size());

        return completeLogin(user, sessionId, AuditConstants.ENTITY_MFA_ENROLLMENT, recoveryCodes);
    }

    // Step 2b: enrolled accounts

    @Override
    @Transactional
    public IssuedTokens verifyMfa(String userId, String sessionId, String code) {
        requirePending(userId, sessionId);
        UserAccount user = requireActiveUser(userId);
        if (!isEnrolled(user)) {
            throw new AppException(AuthErrorCode.MFA_NOT_ENROLLED);
        }

        int attempt = reserveMfaAttempt(sessionId);
        String secret = mfaCipher.decrypt(user.getMfaSecretEncrypted());
        if (!isValidTotp(secret, code)) {
            throw failedMfaAttempt(userId, sessionId, attempt,
                    AuditConstants.ENTITY_MFA_TOTP, AuthErrorCode.MFA_CODE_INVALID);
        }

        return completeLogin(user, sessionId, AuditConstants.ENTITY_MFA_TOTP, null);
    }

    @Override
    @Transactional
    public IssuedTokens verifyRecoveryCode(String userId, String sessionId, String recoveryCode) {
        requirePending(userId, sessionId);
        UserAccount user = requireActiveUser(userId);
        if (!isEnrolled(user)) {
            throw new AppException(AuthErrorCode.MFA_NOT_ENROLLED);
        }

        int attempt = reserveMfaAttempt(sessionId);
        String hash = SecretTokenUtil.sha256Hex(SecretTokenUtil.normalizeRecoveryCode(recoveryCode));
        Optional<MfaRecoveryCode> match = recoveryCodeRepository.findByUser_UserIdAndCodeHashAndIsUsedFalse(userId,
                hash);
        if (match.isEmpty()) {
            throw failedMfaAttempt(userId, sessionId, attempt,
                    AuditConstants.ENTITY_MFA_RECOVERY, AuthErrorCode.RECOVERY_CODE_INVALID);
        }

        MfaRecoveryCode used = match.get();
        used.setIsUsed(true);
        used.setUsedAt(clock.instant());
        recoveryCodeRepository.save(used);
        user.setRecoveryCodeRemaining(Math.max(0, user.getRecoveryCodeRemaining() - 1));
        notifier.notifyRecoveryCodeUsed(userId);

        return completeLogin(user, sessionId, AuditConstants.ENTITY_MFA_RECOVERY, null);
    }

    // Helpers

    private PendingMfa requirePending(String userId, String sessionId) {
        return mfaSessions.find(sessionId)
                .filter(pending -> pending.userId().equals(userId))
                .orElseThrow(() -> new AppException(AuthErrorCode.MFA_SESSION_INVALID));
    }

    private UserAccount requireActiveUser(String userId) {
        UserAccount user = userRepository.findById(userId)
                .orElseThrow(() -> new AppException(AuthErrorCode.MFA_SESSION_INVALID));
        if (!Boolean.TRUE.equals(user.getIsActive())) {
            throw new AppException(AuthErrorCode.ACCOUNT_DISABLED);
        }
        return user;
    }

    private static boolean isEnrolled(UserAccount user) {
        return Boolean.TRUE.equals(user.getMfaEnrolled()) && user.getMfaSecretEncrypted() != null;
    }

    private boolean isValidTotp(String secret, String code) {
        return TotpUtil.verify(secret, code, clock.instant().getEpochSecond());
    }

    /**
     * Counts the attempt before the code is checked so parallel guesses cannot
     * exceed the limit.
     * Rejects outright (and drops the pending session) once the limit is already
     * used up.
     */
    private int reserveMfaAttempt(String sessionId) {
        int attempt = mfaSessions.incrementAttempts(sessionId);
        if (attempt > AuthConstants.MAX_MFA_ATTEMPTS) {
            mfaSessions.remove(sessionId);
            throw new AppException(AuthErrorCode.MFA_ATTEMPTS_EXCEEDED);
        }
        return attempt;
    }

    private AppException failedMfaAttempt(String userId, String sessionId, int attempt,
            String method, AuthErrorCode invalidCode) {
        audit.record(userId, AuditConstants.ACTION_LOGIN, method, AuditConstants.OUTCOME_FAILURE);
        if (attempt >= AuthConstants.MAX_MFA_ATTEMPTS) {
            mfaSessions.remove(sessionId);
            return new AppException(AuthErrorCode.MFA_ATTEMPTS_EXCEEDED);
        }
        return new AppException(invalidCode);
    }

    /**
     * Finishes a login whose second factor has passed: every login starts a new
     * token family, and the
     * pending MFA session is consumed so its token cannot be replayed.
     */
    private IssuedTokens completeLogin(UserAccount user, String sessionId, String method, List<String> recoveryCodes) {
        user.setLastLoginAt(clock.instant());
        userRepository.save(user);

        IssuedTokens tokens = sessionTokenIssuer.issue(user, null);
        mfaSessions.remove(sessionId);
        audit.record(user.getUserId(), AuditConstants.ACTION_LOGIN, method, AuditConstants.OUTCOME_SUCCESS);

        log.info("Login completed for user ID: {} via {}", user.getUserId(), method);
        return recoveryCodes == null ? tokens : tokens.withRecoveryCodes(recoveryCodes);
    }

    private long secondsUntil(Instant instant) {
        return Math.max(0, Duration.between(clock.instant(), instant).toSeconds());
    }
}
