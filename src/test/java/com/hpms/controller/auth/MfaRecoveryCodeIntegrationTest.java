package com.hpms.controller.auth;

import com.hpms.entity.auth.MfaRecoveryCode;
import com.hpms.entity.auth.UserAccount;
import com.hpms.repository.analytics.SystemAuditLogRepository;
import com.hpms.repository.auth.MfaRecoveryCodeRepository;
import com.hpms.repository.auth.UserAccountRepository;
import com.hpms.service.security.token.JwtTokenService;
import com.hpms.util.AesGcmCipher;
import com.hpms.util.SecretTokenUtil;
import com.hpms.util.TotpUtil;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Through the real filter chain, controller, service and (H2) database. */
@SpringBootTest
@AutoConfigureMockMvc
class MfaRecoveryCodeIntegrationTest {

    private static final String SEED_HASH = "$2a$10$p/pL5zuIfQxh81CgOjFDqO4rmzMHRZj.gHzWnofFITPvg8tYJ7Zo.";
    private static final String PASSWORD = "Password@123";
    private static final String URL = "/api/v1/auth/mfa/recovery-codes/regenerate";

    @Autowired private MockMvc mockMvc;
    @Autowired private UserAccountRepository userRepository;
    @Autowired private MfaRecoveryCodeRepository recoveryCodeRepository;
    @Autowired private SystemAuditLogRepository auditLogRepository;
    @Autowired private AesGcmCipher mfaCipher;
    @Autowired private JwtTokenService jwtTokenService;

    // ------------------------------------------------------------------
    // Happy paths
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Password + TOTP: old codes die, 8 new plain 10-char codes work at recovery-verify")
    void regeneratesWithTotp() throws Exception {
        String secret = TotpUtil.generateSecret();
        UserAccount user = enrolledUser("regen_totp", secret);
        String oldCode = seedRecoveryCode(user, "ABCDE23456");
        String access = accessToken(user.getUsername(), secret);

        ResultActions result = regenerate(access, json(PASSWORD, currentCode(secret), null))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.recoveryCodes.length()").value(8));
        List<String> codes = JsonPath.read(result.andReturn().getResponse().getContentAsString(),
                "$.data.recoveryCodes");

        assertThat(codes).doesNotHaveDuplicates().allMatch(c -> c.matches("[A-Z2-9]{10}"));
        assertThat(recoveryCodeRepository.countByUser_UserIdAndIsUsedFalse(user.getUserId())).isEqualTo(8);
        assertThat(recoveryCodeRepository.findByUser_UserIdAndCodeHashAndIsUsedFalse(
                user.getUserId(), SecretTokenUtil.sha256Hex(oldCode))).isEmpty();
        assertThat(userRepository.findById(user.getUserId()).orElseThrow().getRecoveryCodeRemaining()).isEqualTo(8);
        // only hashes are stored
        assertThat(recoveryCodeRepository.findAll()).extracting(MfaRecoveryCode::getCodeHash)
                .doesNotContainAnyElementsOf(codes);

        // an old code no longer logs in, a new one does
        mockMvc.perform(post("/api/v1/auth/mfa/recovery-verify")
                        .header("Authorization", "Bearer " + pendingToken(user.getUsername()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"recoveryCode\":\"" + oldCode + "\"}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/auth/mfa/recovery-verify")
                        .header("Authorization", "Bearer " + pendingToken(user.getUsername()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"recoveryCode\":\"" + codes.get(0) + "\"}"))
                .andExpect(status().isOk());

        assertThat(auditLogRepository.findAll()).anySatisfy(entry -> {
            assertThat(entry.getActionType()).isEqualTo("UPDATE");
            assertThat(entry.getTargetId()).isEqualTo(user.getUserId());
            assertThat(entry.getDataEntity()).isEqualTo("auth.mfa.recovery-codes");
        });
    }

    @Test
    @DisplayName("Password + an unused recovery code is accepted as the second factor")
    void regeneratesWithRecoveryCode() throws Exception {
        String secret = TotpUtil.generateSecret();
        UserAccount user = enrolledUser("regen_code", secret);
        String oldCode = seedRecoveryCode(user, "KLMNP23456");
        String access = accessToken(user.getUsername(), secret);

        regenerate(access, json(PASSWORD, null, " klmnp23456 "))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.recoveryCodes.length()").value(8));

        assertThat(recoveryCodeRepository.findByUser_UserIdAndCodeHashAndIsUsedFalse(
                user.getUserId(), SecretTokenUtil.sha256Hex(oldCode))).isEmpty();
    }

    // ------------------------------------------------------------------
    // Refusals
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Wrong password or wrong code: generic 401 and the old codes stay untouched")
    void wrongProofKeepsOldCodes() throws Exception {
        String secret = TotpUtil.generateSecret();
        UserAccount user = enrolledUser("regen_wrong", secret);
        String oldCode = seedRecoveryCode(user, "ABCDE23456");
        String access = accessToken(user.getUsername(), secret);

        regenerate(access, json("Wrong@123", currentCode(secret), null))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("AUTH_001"));
        regenerate(access, json(PASSWORD, "000000", null))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("AUTH_001"));
        regenerate(access, json(PASSWORD, null, "ZZZZZ99999"))
                .andExpect(status().isUnauthorized());

        assertThat(recoveryCodeRepository.findByUser_UserIdAndCodeHashAndIsUsedFalse(
                user.getUserId(), SecretTokenUtil.sha256Hex(oldCode))).isPresent();
        assertThat(recoveryCodeRepository.countByUser_UserIdAndIsUsedFalse(user.getUserId())).isEqualTo(1);
        // refusals are audited even though the request did not change anything
        assertThat(auditLogRepository.findAll()).anySatisfy(entry -> {
            assertThat(entry.getTargetId()).isEqualTo(user.getUserId());
            assertThat(entry.getOutcome()).isNotEqualTo("SUCCESS");
        });
    }

    @Test
    @DisplayName("Five failures lock the account, after which even correct proofs get 423")
    void locksAfterRepeatedFailures() throws Exception {
        String secret = TotpUtil.generateSecret();
        UserAccount user = enrolledUser("regen_lock", secret);
        String access = accessToken(user.getUsername(), secret);

        for (int i = 0; i < 4; i++) {
            regenerate(access, json("Wrong@123", "000000", null)).andExpect(status().isUnauthorized());
        }
        regenerate(access, json("Wrong@123", "000000", null)).andExpect(status().isLocked());
        regenerate(access, json(PASSWORD, currentCode(secret), null)).andExpect(status().isLocked());
    }

    @Test
    @DisplayName("Sending none or both second factors, or malformed codes, is a 400")
    void validatesTheBody() throws Exception {
        String secret = TotpUtil.generateSecret();
        UserAccount user = enrolledUser("regen_valid", secret);
        String access = accessToken(user.getUsername(), secret);

        regenerate(access, json(PASSWORD, null, null)).andExpect(status().isBadRequest());
        regenerate(access, json(PASSWORD, "123456", "ABCDE23456")).andExpect(status().isBadRequest());
        regenerate(access, json(PASSWORD, "12ab56", null)).andExpect(status().isBadRequest());
        regenerate(access, json("", "123456", null)).andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("An account without MFA gets 409 (AUTH_008)")
    void notEnrolledIsConflict() throws Exception {
        UserAccount user = userRepository.save(UserAccount.builder()
                .userId("usr_" + UUID.randomUUID()).username("regen_none").passwordHash(SEED_HASH)
                .role("DOCTOR").isActive(true).build());
        String access = jwtTokenService.issueAccessToken(
                user.getUserId(), user.getRole(), UUID.randomUUID().toString(), List.of());

        regenerate(access, json(PASSWORD, "123456", null))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("AUTH_008"));
    }

    // ------------------------------------------------------------------
    // Who may call it
    // ------------------------------------------------------------------

    @Test
    @DisplayName("No token is 401; a pending-MFA token is 403, so the second factor cannot be bypassed")
    void requiresAFullAccessToken() throws Exception {
        String secret = TotpUtil.generateSecret();
        UserAccount user = enrolledUser("regen_auth", secret);

        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON)
                        .content(json(PASSWORD, currentCode(secret), null)))
                .andExpect(status().isUnauthorized());
        regenerate(pendingToken(user.getUsername()), json(PASSWORD, currentCode(secret), null))
                .andExpect(status().isForbidden());
    }

    // ------------------------------------------------------------------
    // helpers
    // ------------------------------------------------------------------

    private ResultActions regenerate(String token, String body) throws Exception {
        MockHttpServletRequestBuilder request = post(URL).contentType(MediaType.APPLICATION_JSON).content(body);
        return mockMvc.perform(request.header("Authorization", "Bearer " + token));
    }

    private static String json(String password, String code, String recoveryCode) {
        StringBuilder sb = new StringBuilder("{\"currentPassword\":\"").append(password).append('"');
        if (code != null) {
            sb.append(",\"code\":\"").append(code).append('"');
        }
        if (recoveryCode != null) {
            sb.append(",\"recoveryCode\":\"").append(recoveryCode).append('"');
        }
        return sb.append('}').toString();
    }

    private String pendingToken(String username) throws Exception {
        String response = mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.data.mfaToken");
    }

    private String accessToken(String username, String secret) throws Exception {
        String response = mockMvc.perform(post("/api/v1/auth/mfa/verify")
                        .header("Authorization", "Bearer " + pendingToken(username))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + currentCode(secret) + "\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.data.accessToken");
    }

    private static String currentCode(String secret) {
        return TotpUtil.generateCode(secret, Instant.now().getEpochSecond());
    }

    private UserAccount enrolledUser(String username, String secret) {
        return userRepository.save(UserAccount.builder()
                .userId("usr_" + UUID.randomUUID())
                .username(username)
                .passwordHash(SEED_HASH)
                .role("DOCTOR")
                .isActive(true)
                .mfaEnrolled(true)
                .mfaSecretEncrypted(mfaCipher.encrypt(secret))
                .build());
    }

    private String seedRecoveryCode(UserAccount user, String plain) {
        user.setRecoveryCodeRemaining(1);
        userRepository.save(user);
        recoveryCodeRepository.save(MfaRecoveryCode.builder()
                .recoveryCodeId("mrc_" + UUID.randomUUID())
                .user(user)
                .codeHash(SecretTokenUtil.sha256Hex(plain))
                .build());
        return plain;
    }
}
