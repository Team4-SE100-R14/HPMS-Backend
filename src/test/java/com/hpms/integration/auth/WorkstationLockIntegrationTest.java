package com.hpms.integration.auth;

import com.hpms.constant.AuditConstants;
import com.hpms.constant.AuthConstants;
import com.hpms.constant.RedisKeys;
import com.hpms.entity.analytics.SystemAuditLog;
import com.hpms.entity.auth.Session;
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
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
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
    @Autowired private PlatformTransactionManager transactionManager;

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

    /** Verifies an access token issued before a refresh is blocked by the lock and works again after the unlock. */
    @Test
    @DisplayName("Should block an older access token of the same login while locked, with and without the Redis copy")
    void shouldBlockTokenIssuedBeforeRefresh() throws Exception {
        UserAccount doctor = createEnrolledUser("doc_older_token", "DOCTOR");
        AuthenticatedSession original = signIn(doctor, "/api/v1/auth/staff/login");
        MvcResult refreshed = mockMvc.perform(post("/api/v1/auth/refresh").cookie(original.refreshCookie()))
                .andExpect(status().isOk())
                .andReturn();
        String currentToken = JsonPath.read(refreshed.getResponse().getContentAsString(), "$.data.accessToken");
        Cookie currentCookie = refreshed.getResponse().getCookie(AuthConstants.REFRESH_COOKIE_NAME);
        expectProfileStatus(original.accessToken(), 200);

        mockMvc.perform(post(WORKSTATION_BASE + "/lock").header("Authorization", "Bearer " + currentToken))
                .andExpect(status().isOk());

        expectProfileStatus(original.accessToken(), 423);
        redis.delete(RedisKeys.WORKSTATION_LOCK + original.sessionId());
        expectProfileStatus(original.accessToken(), 423);

        mockMvc.perform(post(WORKSTATION_BASE + "/unlock")
                        .cookie(currentCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isOk());
        expectProfileStatus(original.accessToken(), 200);
    }

    /** Verifies the lock of one login does not reach another device of the same user. */
    @Test
    @DisplayName("Should not lock another login of the same user")
    void shouldNotLockAnotherLogin() throws Exception {
        UserAccount doctor = createEnrolledUser("doc_two_devices", "DOCTOR");
        AuthenticatedSession desktop = signIn(doctor, "/api/v1/auth/staff/login");
        assertThat(sessionRepository.existsLockedWorkstationInFamilyOf(desktop.sessionId())).isFalse();

        mockMvc.perform(post(WORKSTATION_BASE + "/lock").header("Authorization", "Bearer " + desktop.accessToken()))
                .andExpect(status().isOk());
        Session laptop = sessionRepository.save(Session.builder()
                .id("ses_laptop").familyId("ses_laptop").user(doctor).refreshToken("laptop-hash")
                .expiredAt(Instant.now().plusSeconds(3600)).build());

        assertThat(sessionRepository.existsLockedWorkstationInFamilyOf(desktop.sessionId())).isTrue();
        assertThat(sessionRepository.existsLockedWorkstationInFamilyOf(laptop.getId())).isFalse();
    }

    /** Verifies a locked workstation can be logged out with the cookie alone, once its access token has expired. */
    @Test
    @DisplayName("Should log a locked workstation out with only the refresh cookie")
    void shouldLogOutLockedWorkstationWithCookieOnly() throws Exception {
        UserAccount nurse = createEnrolledUser("nurse_cookie_logout", "NURSE");
        AuthenticatedSession session = signIn(nurse, "/api/v1/auth/staff/login");
        mockMvc.perform(post(WORKSTATION_BASE + "/lock").header("Authorization", "Bearer " + session.accessToken()))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/auth/logout").cookie(session.refreshCookie()))
                .andExpect(status().isOk())
                .andExpect(cookie().maxAge(AuthConstants.REFRESH_COOKIE_NAME, 0));

        assertThat(sessionRepository.findById(session.sessionId())).hasValueSatisfying(stored -> {
            assertThat(stored.getRevokeAt()).isNotNull();
            assertThat(stored.isWorkstationLocked()).isFalse();
        });
        expectProfileStatus(session.accessToken(), 401);
        mockMvc.perform(post("/api/v1/auth/logout").cookie(session.refreshCookie()))
                .andExpect(status().isUnauthorized());
    }

    /** Verifies parallel guesses through the cookie are counted one by one: the fifth one ends the session. */
    @Test
    @DisplayName("Should count every one of the wrong passwords sent at the same time with the refresh cookie")
    void shouldCountParallelGuessesWithCookie() throws Exception {
        AuthenticatedSession session = signInAndLock("doc_parallel_cookie");

        List<String> codes = sendInParallel(8, () -> post(WORKSTATION_BASE + "/unlock")
                .cookie(session.refreshCookie())
                .contentType(MediaType.APPLICATION_JSON).content("{\"password\":\"WrongPassword@1\"}"));

        assertThat(codes).filteredOn("AUTH_016"::equals).hasSize(4);
        assertThat(codes).filteredOn("AUTH_017"::equals).hasSize(1);
        assertThat(codes).filteredOn("AUTH_011"::equals).hasSize(3);
        assertThat(sessionRepository.findById(session.sessionId()).orElseThrow().getRevokeAt()).isNotNull();
    }

    /** Verifies a guess through the token alone is answered only when it was counted; the others get a conflict. */
    @Test
    @DisplayName("Should answer no more guesses than it counts when they are sent at the same time with the token")
    void shouldAnswerOnlyCountedGuessesWithToken() throws Exception {
        AuthenticatedSession session = signInAndLock("doc_parallel_token");

        List<String> codes = sendInParallel(8, () -> post(WORKSTATION_BASE + "/unlock")
                .header("Authorization", "Bearer " + session.accessToken())
                .contentType(MediaType.APPLICATION_JSON).content("{\"password\":\"WrongPassword@1\"}"));

        long answered = codes.stream().filter("AUTH_016"::equals).count();
        assertThat(answered).isBetween(1L, 4L);
        Session stored = sessionRepository.findById(session.sessionId()).orElseThrow();
        if (stored.getRevokeAt() == null) {
            assertThat(stored.isWorkstationLocked()).isTrue();
            assertThat(stored.getUnlockFailedAttempts()).isEqualTo((int) answered);
            assertThat(codes).containsOnly("AUTH_016", "SYS_007");
        } else {
            assertThat(answered).isEqualTo(4);
        }
    }

    /** Verifies every tab that locks at the same time succeeds. */
    @Test
    @DisplayName("Should lock the workstation when several tabs ask for it at the same time")
    void shouldLockFromSeveralTabsAtOnce() throws Exception {
        UserAccount doctor = createEnrolledUser("doc_tabs", "DOCTOR");
        AuthenticatedSession session = signIn(doctor, "/api/v1/auth/staff/login");

        List<String> codes = sendInParallel(6, () -> post(WORKSTATION_BASE + "/lock")
                .header("Authorization", "Bearer " + session.accessToken()));

        assertThat(codes).containsOnly("OK");
        assertThat(sessionRepository.findById(session.sessionId()).orElseThrow().isWorkstationLocked()).isTrue();
    }

    /** Verifies ending a session wins over a request that read it before, and keeps the first end time. */
    @Test
    @DisplayName("Should refuse to write back a session that was ended after it was read")
    void shouldNotReviveAnEndedSession() throws Exception {
        AuthenticatedSession session = signInAndLock("doc_stale");
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        Session readBefore = sessionRepository.findById(session.sessionId()).orElseThrow();
        Instant endedAt = Instant.parse("2026-12-13T10:00:00Z");
        for (Instant time : List.of(endedAt, endedAt.plusSeconds(60))) {
            transaction.executeWithoutResult(ignored ->
                    sessionRepository.revokeAll(List.of(session.sessionId()), time));
        }

        readBefore.setWorkstationLockedAt(null);
        assertThatThrownBy(() -> sessionRepository.save(readBefore))
                .isInstanceOf(OptimisticLockingFailureException.class);

        Session stored = sessionRepository.findById(session.sessionId()).orElseThrow();
        assertThat(stored.getRevokeAt()).isEqualTo(endedAt);
        assertThat(stored.isWorkstationLocked()).isFalse();
    }

    /** Signs a doctor in and locks the workstation. */
    private AuthenticatedSession signInAndLock(String username) throws Exception {
        AuthenticatedSession session = signIn(createEnrolledUser(username, "DOCTOR"), "/api/v1/auth/staff/login");
        mockMvc.perform(post(WORKSTATION_BASE + "/lock").header("Authorization", "Bearer " + session.accessToken()))
                .andExpect(status().isOk());
        return session;
    }

    /** Sends the same request from several threads released together; returns the error codes, "OK" for a success. */
    private List<String> sendInParallel(int count, Supplier<RequestBuilder> request) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService threads = Executors.newFixedThreadPool(count)) {
            List<Future<String>> answers = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                answers.add(threads.submit(() -> {
                    start.await();
                    MockHttpServletResponse response = mockMvc.perform(request.get()).andReturn().getResponse();
                    return response.getStatus() == 200 ? "OK"
                            : JsonPath.<String>read(response.getContentAsString(), "$.errorCode");
                }));
            }
            start.countDown();
            List<String> codes = new ArrayList<>();
            for (Future<String> answer : answers) {
                codes.add(answer.get());
            }
            return codes;
        }
    }

    /** Reads the caller's profile with the token and checks the HTTP status. */
    private void expectProfileStatus(String accessToken, int expectedStatus) throws Exception {
        mockMvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer " + accessToken))
                .andExpect(status().is(expectedStatus));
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
