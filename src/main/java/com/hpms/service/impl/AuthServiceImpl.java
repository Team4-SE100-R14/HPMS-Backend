package com.hpms.service.impl;

import com.hpms.dto.request.LoginRequest;
import com.hpms.dto.response.AuthTokenResponse;
import com.hpms.dto.response.LoginResponse;
import com.hpms.dto.response.MfaSetupResponse;
import com.hpms.dto.response.MfaStep;
import com.hpms.entity.auth.MfaRecoveryCode;
import com.hpms.entity.auth.Session;
import com.hpms.entity.auth.UserAccount;
import com.hpms.exception.AppException;
import com.hpms.exception.AuthErrorCode;
import com.hpms.repository.MedicalStaffRepository;
import com.hpms.repository.MfaRecoveryCodeRepository;
import com.hpms.repository.PatientRepository;
import com.hpms.repository.SessionRepository;
import com.hpms.repository.UserAccountRepository;
import com.hpms.service.AuthService;
import com.hpms.service.IssuedTokens;
import com.hpms.service.security.AuthAuditRecorder;
import com.hpms.service.security.JwtTokenService;
import com.hpms.service.security.LoginAttemptTracker;
import com.hpms.service.security.MfaSessionStore;
import com.hpms.service.security.MfaSessionStore.PendingMfa;
import com.hpms.service.security.SecurityNotifier;
import com.hpms.util.AesGcmCipher;
import com.hpms.util.AuthConstants;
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
    private final SessionRepository sessionRepository;
    private final MfaRecoveryCodeRepository recoveryCodeRepository;
    private final PasswordEncoder passwordEncoder;
    private final LoginAttemptTracker loginAttempts;
    private final MfaSessionStore mfaSessions;
    private final JwtTokenService jwtTokenService;
    private final AesGcmCipher mfaCipher;
    private final AuthAuditRecorder audit;
    private final SecurityNotifier notifier;
    private final Clock clock;

    /** Verified against when the username is unknown, so timing does not reveal account existence. */
    private final String dummyPasswordHash;

    public AuthServiceImpl(UserAccountRepository userRepository,
                           MedicalStaffRepository medicalStaffRepository,
                           PatientRepository patientRepository,
                           SessionRepository sessionRepository,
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
        this.sessionRepository = sessionRepository;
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
    public LoginResponse login(LoginRequest request) {
        String identifier = request.identifier().trim();
        Optional<UserAccount> found = resolveAccount(identifier);

        // Lockout follows the account, not the identifier typed, so alternating between username,
        // staff code and patient code cannot multiply the allowed attempts.
        String attemptKey = found.map(UserAccount::getUserId).orElse("unknown:" + identifier);
        if (loginAttempts.isLocked(attemptKey)) {
            throw new AppException(AuthErrorCode.ACCOUNT_LOCKED);
        }

        String hashToCheck = found.map(UserAccount::getPasswordHash).orElse(dummyPasswordHash);
        boolean passwordMatches = passwordEncoder.matches(request.password(), hashToCheck);

        if (found.isEmpty() || !passwordMatches) {
            throw failedPassword(attemptKey, found.orElse(null));
        }

        UserAccount user = found.get();
        if (!Boolean.TRUE.equals(user.getIsActive())) {
            audit.record(user.getUserId(), AuthAuditRecorder.ACTION_LOGIN,
                    AuthAuditRecorder.ENTITY_PASSWORD, AuthAuditRecorder.OUTCOME_FAILURE);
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

    /** Matches the identifier against usernames first, then staff codes, then patient codes. */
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

    private AppException failedPassword(String attemptKey, UserAccount user) {
        boolean nowLocked = loginAttempts.recordFailure(attemptKey);
        if (user != null) {
            audit.record(user.getUserId(), AuthAuditRecorder.ACTION_LOGIN,
                    AuthAuditRecorder.ENTITY_PASSWORD, AuthAuditRecorder.OUTCOME_FAILURE);
        }
        if (nowLocked) {
            if (user != null) {
                audit.record(user.getUserId(), AuthAuditRecorder.ACTION_AUTO_LOCK,
                        AuthAuditRecorder.ENTITY_PASSWORD, AuthAuditRecorder.OUTCOME_SUCCESS);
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
                    AuthAuditRecorder.ENTITY_MFA_ENROLLMENT, AuthErrorCode.MFA_CODE_INVALID);
        }

        // Only now does the secret leave temporary storage and become part of the account.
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

        return completeLogin(user, sessionId, AuthAuditRecorder.ENTITY_MFA_ENROLLMENT, recoveryCodes);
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
                    AuthAuditRecorder.ENTITY_MFA_TOTP, AuthErrorCode.MFA_CODE_INVALID);
        }

        return completeLogin(user, sessionId, AuthAuditRecorder.ENTITY_MFA_TOTP, null);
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
        Optional<MfaRecoveryCode> match =
                recoveryCodeRepository.findByUser_UserIdAndCodeHashAndIsUsedFalse(userId, hash);
        if (match.isEmpty()) {
            throw failedMfaAttempt(userId, sessionId, attempt,
                    AuthAuditRecorder.ENTITY_MFA_RECOVERY, AuthErrorCode.RECOVERY_CODE_INVALID);
        }

        MfaRecoveryCode used = match.get();
        used.setIsUsed(true);
        used.setUsedAt(clock.instant());
        recoveryCodeRepository.save(used);
        user.setRecoveryCodeRemaining(Math.max(0, user.getRecoveryCodeRemaining() - 1));
        notifier.notifyRecoveryCodeUsed(userId);

        return completeLogin(user, sessionId, AuthAuditRecorder.ENTITY_MFA_RECOVERY, null);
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
     * Counts the attempt before the code is checked so parallel guesses cannot exceed the limit.
     * Rejects outright (and drops the pending session) once the limit is already used up.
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
        audit.record(userId, AuthAuditRecorder.ACTION_LOGIN, method, AuthAuditRecorder.OUTCOME_FAILURE);
        if (attempt >= AuthConstants.MAX_MFA_ATTEMPTS) {
            mfaSessions.remove(sessionId);
            return new AppException(AuthErrorCode.MFA_ATTEMPTS_EXCEEDED);
        }
        return new AppException(invalidCode);
    }

    private IssuedTokens completeLogin(UserAccount user, String sessionId, String method, List<String> recoveryCodes) {
        Instant now = clock.instant();
        user.setLastLoginAt(now);
        userRepository.save(user);

        String refreshToken = SecretTokenUtil.generateRefreshToken();
        sessionRepository.save(Session.builder()
                .id("ses_" + UUID.randomUUID())
                .user(user)
                .refreshToken(SecretTokenUtil.sha256Hex(refreshToken))
                .createdAt(now)
                .expiredAt(now.plus(AuthConstants.REFRESH_TOKEN_TTL))
                .build());

        String accessToken = jwtTokenService.issueAccessToken(user.getUserId(), user.getRole());
        mfaSessions.remove(sessionId);
        audit.record(user.getUserId(), AuthAuditRecorder.ACTION_LOGIN, method, AuthAuditRecorder.OUTCOME_SUCCESS);

        log.info("Login completed for user ID: {} via {}", user.getUserId(), method);
        AuthTokenResponse body = new AuthTokenResponse(
                accessToken, "Bearer", AuthConstants.ACCESS_TOKEN_TTL.toSeconds(), user.getRole(), recoveryCodes);
        return new IssuedTokens(body, refreshToken, AuthConstants.REFRESH_TOKEN_TTL);
    }

    private long secondsUntil(Instant instant) {
        return Math.max(0, Duration.between(clock.instant(), instant).toSeconds());
    }
}
