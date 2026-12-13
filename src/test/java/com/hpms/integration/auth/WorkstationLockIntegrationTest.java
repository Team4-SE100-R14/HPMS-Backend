package com.hpms.integration.auth;

import com.hpms.constant.AuditConstants;
import com.hpms.constant.AuthConstants;
import com.hpms.constant.RedisKeys;
import com.hpms.entity.analytics.SystemAuditLog;
import com.hpms.entity.auth.UserAccount;
import com.hpms.integration.AbstractIntegrationTest;
import com.hpms.repository.analytics.SystemAuditLogRepository;
import com.hpms.repository.auth.SessionRepository;
import com.hpms.repository.auth.UserAccountRepository;
import com.hpms.util.AesGcmCipher;
import com.hpms.util.TotpUtil;
import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end integration tests for temporary workstation screen lock and unlock
 * using real PostgreSQL and Redis containers.
 */
class WorkstationLockIntegrationTest extends AbstractIntegrationTest {

    private static final String SEED_HASH = "$2a$10$p/pL5zuIfQxh81CgOjFDqO4rmzMHRZj.gHzWnofFITPvg8tYJ7Zo.";
    private static final String PASSWORD = "Password@123";
    private static final String WORKSTATION_BASE = "/api/v1/auth/workstation";

    @Autowired private UserAccountRepository userRepository;
    @Autowired private SessionRepository sessionRepository;
    @Autowired private SystemAuditLogRepository auditLogRepository;
    @Autowired private AesGcmCipher mfaCipher;
    @Autowired private StringRedisTemplate redis;

    private record AuthenticatedSession(String accessToken, Cookie refreshCookie, String sessionId) {
    }

    /** Verifies lock blocks APIs and refresh, while valid password unlock restores access via cookie. */
    @Test
    @DisplayName("Should lock clinical workstation, block API and refresh, and unlock cleanly via refresh cookie")
    void shouldLockBlockAndUnlockWorkstation() throws Exception {
        UserAccount doctor = createEnrolledUser("doc_lock", "DOCTOR");
        AuthenticatedSession session = signIn(doctor, "/api/v1/auth/staff/login");

        mockMvc.perform(post(WORKSTATION_BASE + "/lock")
                        .header("Authorization", "Bearer " + session.accessToken()))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.locked").value(true))
                .andExpect(jsonPath("$.data.maxAttempts").value(5))
                .andExpect(jsonPath("$.data.inactivityTimeoutSeconds").value(900));

        // Both business/account APIs and /refresh must reject while workstation is locked.
        mockMvc.perform(get("/api/v1/auth/me")
                        .header("Authorization", "Bearer " + session.accessToken()))
                .andExpect(status().isLocked())
                .andExpect(jsonPath("$.errorCode").value("AUTH_014"));

        mockMvc.perform(post("/api/v1/auth/refresh")
                        .cookie(session.refreshCookie()))
                .andExpect(status().isLocked())
                .andExpect(jsonPath("$.errorCode").value("AUTH_014"));

        mockMvc.perform(get(WORKSTATION_BASE + "/status")
                        .cookie(session.refreshCookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.locked").value(true))
                .andExpect(jsonPath("$.data.failedAttempts").value(0));

        // Unlock using only the HttpOnly refresh cookie (mirrors an expired access token after > 15m idle).
        MvcResult unlockResult = mockMvc.perform(post(WORKSTATION_BASE + "/unlock")
                        .cookie(session.refreshCookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(cookie().exists(AuthConstants.REFRESH_COOKIE_NAME))
                .andExpect(jsonPath("$.data.accessToken").isNotEmpty())
                .andReturn();

        String newAccessToken = JsonPath.read(unlockResult.getResponse().getContentAsString(), "$.data.accessToken");

        mockMvc.perform(get("/api/v1/auth/me")
                        .header("Authorization", "Bearer " + newAccessToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.username").value("doc_lock"));

        List<SystemAuditLog> logs = auditLogRepository.findAll();
        assertThat(logs).anyMatch(entry -> AuditConstants.ACTION_LOCK.equals(entry.getActionType())
                && AuditConstants.ENTITY_WORKSTATION_LOCK.equals(entry.getDataEntity()));
        assertThat(logs).anyMatch(entry -> AuditConstants.ACTION_UPDATE.equals(entry.getActionType())
                && AuditConstants.ENTITY_WORKSTATION_UNLOCK.equals(entry.getDataEntity())
                && AuditConstants.OUTCOME_SUCCESS.equals(entry.getOutcome()));
    }

    /** Verifies 5 consecutive wrong unlock passwords permanently revoke the entire session and clear cookie. */
    @Test
    @DisplayName("Should revoke session completely after 5 consecutive wrong unlock passwords")
    void shouldRevokeSessionAfterFiveWrongUnlockPasswords() throws Exception {
        UserAccount admin = createEnrolledUser("admin_lock", "ADMIN");
        AuthenticatedSession session = signIn(admin, "/api/v1/auth/staff/login");

        mockMvc.perform(post(WORKSTATION_BASE + "/lock")
                        .header("Authorization", "Bearer " + session.accessToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.inactivityTimeoutSeconds").value(600));

        for (int attempt = 1; attempt <= 4; attempt++) {
            mockMvc.perform(post(WORKSTATION_BASE + "/unlock")
                            .cookie(session.refreshCookie())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"password\":\"WrongPassword@1\"}"))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.errorCode").value("AUTH_016"));
        }

        // Fifth wrong attempt terminates the session immediately.
        mockMvc.perform(post(WORKSTATION_BASE + "/unlock")
                        .cookie(session.refreshCookie())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"WrongPassword@1\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(cookie().maxAge(AuthConstants.REFRESH_COOKIE_NAME, 0))
                .andExpect(jsonPath("$.errorCode").value("AUTH_017"));

        assertThat(sessionRepository.findById(session.sessionId())).hasValueSatisfying(stored ->
                assertThat(stored.getRevokeAt()).isNotNull());

        // Revoked access token and refresh cookie must no longer be accepted.
        mockMvc.perform(get("/api/v1/auth/me")
                        .header("Authorization", "Bearer " + session.accessToken()))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/v1/auth/refresh")
                        .cookie(session.refreshCookie()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("AUTH_011"));
    }

    /** Verifies the lock and the wrong-password count live on the session row, not only in Redis. */
    @Test
    @DisplayName("Should keep the workstation locked and count wrong passwords when the Redis copy is gone")
    void shouldKeepLockWhenCacheIsLost() throws Exception {
        UserAccount doctor = createEnrolledUser("doc_cache", "DOCTOR");
        AuthenticatedSession session = signIn(doctor, "/api/v1/auth/staff/login");

        mockMvc.perform(post(WORKSTATION_BASE + "/lock")
                        .header("Authorization", "Bearer " + session.accessToken()))
                .andExpect(status().isOk());
        redis.delete(RedisKeys.WORKSTATION_LOCK + session.sessionId());

        mockMvc.perform(get("/api/v1/auth/me")
                        .header("Authorization", "Bearer " + session.accessToken()))
                .andExpect(status().isLocked())
                .andExpect(jsonPath("$.errorCode").value("AUTH_014"));

        for (int attempt = 1; attempt <= 2; attempt++) {
            redis.delete(RedisKeys.WORKSTATION_LOCK + session.sessionId());
            mockMvc.perform(post(WORKSTATION_BASE + "/unlock")
                            .cookie(session.refreshCookie())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"password\":\"WrongPassword@1\"}"))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.errorCode").value("AUTH_016"));
        }

        assertThat(sessionRepository.findById(session.sessionId())).hasValueSatisfying(stored -> {
            assertThat(stored.getWorkstationLockedAt()).isNotNull();
            assertThat(stored.getUnlockFailedAttempts()).isEqualTo(2);
        });
    }

    /** Verifies logout remains allowed while workstation is locked and clears the session. */
    @Test
    @DisplayName("Should allow logout directly from a locked workstation screen")
    void shouldAllowLogoutWhileWorkstationLocked() throws Exception {
        UserAccount nurse = createEnrolledUser("nurse_lock", "NURSE");
        AuthenticatedSession session = signIn(nurse, "/api/v1/auth/staff/login");

        mockMvc.perform(post(WORKSTATION_BASE + "/lock")
                        .header("Authorization", "Bearer " + session.accessToken()))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/auth/logout")
                        .header("Authorization", "Bearer " + session.accessToken()))
                .andExpect(status().isOk())
                .andExpect(cookie().maxAge(AuthConstants.REFRESH_COOKIE_NAME, 0));

        assertThat(sessionRepository.findById(session.sessionId())).hasValueSatisfying(stored ->
                assertThat(stored.getRevokeAt()).isNotNull());
    }

    /** Verifies patient accounts are denied access to workstation locking with HTTP 403. */
    @Test
    @DisplayName("Should deny workstation lock for patient accounts")
    void shouldDenyWorkstationLockForPatient() throws Exception {
        UserAccount patient = createEnrolledUser("patient_lock", "PATIENT");
        AuthenticatedSession session = signIn(patient, "/api/v1/auth/patient/login");

        mockMvc.perform(post(WORKSTATION_BASE + "/lock")
                        .header("Authorization", "Bearer " + session.accessToken()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("AUTH_018"));
    }

    /** Creates an MFA-enrolled user with the specified role and seed password. */
    private UserAccount createEnrolledUser(String username, String role) {
        String secret = TotpUtil.generateSecret();
        return userRepository.save(UserAccount.builder()
                .userId("usr_" + UUID.randomUUID())
                .username(username)
                .passwordHash(SEED_HASH)
                .role(role)
                .isActive(true)
                .mfaEnrolled(true)
                .mfaSecretEncrypted(mfaCipher.encrypt(secret))
                .build());
    }

    /** Executes login + TOTP MFA and returns the access token, refresh cookie, and session id. */
    private AuthenticatedSession signIn(UserAccount user, String loginPath) throws Exception {
        String secret = mfaCipher.decrypt(user.getMfaSecretEncrypted());
        String loginBody = mockMvc.perform(post(loginPath)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"identifier\":\"" + user.getUsername() + "\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String mfaToken = JsonPath.read(loginBody, "$.data.mfaToken");
        String totpCode = TotpUtil.generateCode(secret, Instant.now().getEpochSecond());

        MvcResult verifyResult = mockMvc.perform(post("/api/v1/auth/mfa/verify")
                        .header("Authorization", "Bearer " + mfaToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + totpCode + "\"}"))
                .andExpect(status().isOk())
                .andReturn();

        String verifyBody = verifyResult.getResponse().getContentAsString();
        String accessToken = JsonPath.read(verifyBody, "$.data.accessToken");
        Cookie refreshCookie = verifyResult.getResponse().getCookie(AuthConstants.REFRESH_COOKIE_NAME);
        String payloadJson = new String(Base64.getUrlDecoder().decode(accessToken.split("\\.")[1]),
                StandardCharsets.UTF_8);
        String sessionId = JsonPath.read(payloadJson, "$.sid");
        return new AuthenticatedSession(accessToken, refreshCookie, sessionId);
    }
}
