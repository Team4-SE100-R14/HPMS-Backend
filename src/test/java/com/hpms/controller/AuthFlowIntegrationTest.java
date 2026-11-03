package com.hpms.controller;

import com.hpms.entity.auth.Department;
import com.hpms.entity.auth.MedicalStaff;
import com.hpms.entity.auth.StaffDepartment;
import com.hpms.entity.auth.UserAccount;
import com.hpms.entity.patient.Patient;
import com.hpms.repository.MedicalStaffRepository;
import com.hpms.repository.MfaRecoveryCodeRepository;
import com.hpms.repository.PatientRepository;
import com.hpms.repository.SessionRepository;
import com.hpms.repository.SystemAuditLogRepository;
import com.hpms.repository.UserAccountRepository;
import com.hpms.util.AesGcmCipher;
import com.hpms.util.SecretTokenUtil;
import com.hpms.util.TotpUtil;
import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end login flow (H2, full Spring context) against accounts that use the same BCrypt hash
 * and password as the development seed ({@code db/seed/02_seed_role_accounts.sql}).
 */
@SpringBootTest
@AutoConfigureMockMvc
class AuthFlowIntegrationTest {

    /** BCrypt hash of the seed password "Password@123" (see db/seed/README.md). */
    private static final String SEED_HASH = "$2a$10$p/pL5zuIfQxh81CgOjFDqO4rmzMHRZj.gHzWnofFITPvg8tYJ7Zo.";
    private static final String SEED_PASSWORD = "Password@123";

    @Autowired private MockMvc mockMvc;
    @Autowired private UserAccountRepository userRepository;
    @Autowired private MedicalStaffRepository medicalStaffRepository;
    @Autowired private PatientRepository patientRepository;
    @Autowired private MfaRecoveryCodeRepository recoveryCodeRepository;
    @Autowired private SessionRepository sessionRepository;
    @Autowired private SystemAuditLogRepository auditLogRepository;
    @Autowired private AesGcmCipher mfaCipher;
    @Autowired private EntityManager entityManager;
    @Autowired private PlatformTransactionManager transactionManager;

    // ------------------------------------------------------------------
    // Happy paths
    // ------------------------------------------------------------------

    @Test
    @DisplayName("First login: password -> QR setup -> confirm OTP -> session + 8 recovery codes")
    void shouldEnrollMfaOnFirstLogin() throws Exception {
        UserAccount user = createUser("doctor_first", "DOCTOR", true);

        ResultActions login = login(user.getUsername(), SEED_PASSWORD)
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.nextStep").value("MFA_SETUP"))
                .andExpect(jsonPath("$.data.accessToken").doesNotExist());
        String mfaToken = read(login, "$.data.mfaToken");

        String setupBody = body(post("/api/v1/auth/mfa/setup").header("Authorization", "Bearer " + mfaToken)
                .contentType(MediaType.APPLICATION_JSON), 200);
        String secret = JsonPath.read(setupBody, "$.data.secret");
        assertThat((String) JsonPath.read(setupBody, "$.data.otpAuthUri"))
                .startsWith("otpauth://totp/HPMS:doctor_first").contains("secret=" + secret);

        // Nothing is persisted on the account until the first OTP is confirmed.
        UserAccount beforeConfirm = userRepository.findById(user.getUserId()).orElseThrow();
        assertThat(beforeConfirm.getMfaEnrolled()).isFalse();
        assertThat(beforeConfirm.getMfaSecretEncrypted()).isNull();

        ResultActions confirm = mockMvc.perform(post("/api/v1/auth/mfa/setup/confirm")
                        .header("Authorization", "Bearer " + mfaToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + currentCode(secret) + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.data.role").value("DOCTOR"))
                .andExpect(jsonPath("$.data.recoveryCodes.length()").value(8))
                .andExpect(cookie().httpOnly("refresh_token", true))
                .andExpect(cookie().sameSite("refresh_token", "Strict"))
                .andExpect(cookie().path("refresh_token", "/api/v1/auth"));
        List<String> recoveryCodes = JsonPath.read(confirm.andReturn().getResponse().getContentAsString(),
                "$.data.recoveryCodes");

        UserAccount enrolled = userRepository.findById(user.getUserId()).orElseThrow();
        assertThat(enrolled.getMfaEnrolled()).isTrue();
        assertThat(enrolled.getMfaSecretEncrypted()).isNotEqualTo(secret);
        assertThat(mfaCipher.decrypt(enrolled.getMfaSecretEncrypted())).isEqualTo(secret);
        assertThat(enrolled.getRecoveryCodeRemaining()).isEqualTo(8);
        assertThat(enrolled.getLastLoginAt()).isNotNull();
        assertThat(recoveryCodeRepository.countByUser_UserIdAndIsUsedFalse(user.getUserId())).isEqualTo(8);
        assertThat(recoveryCodes).allSatisfy(code ->
                assertThat(recoveryCodeRepository.findByUser_UserIdAndCodeHashAndIsUsedFalse(
                        user.getUserId(), SecretTokenUtil.sha256Hex(code))).isPresent());
        assertThat(sessionRepository.findAll()).anySatisfy(session -> {
            assertThat(session.getUser().getUserId()).isEqualTo(user.getUserId());
            assertThat(session.getRefreshToken()).hasSize(64); // SHA-256 hex, never the raw token
        });
        assertThat(auditLogRepository.findAll()).anySatisfy(entry -> {
            assertThat(entry.getActionType()).isEqualTo("LOGIN");
            assertThat(entry.getOutcome()).isEqualTo("SUCCESS");
            assertThat(entry.getTargetId()).isEqualTo(user.getUserId());
        });
    }

    @Test
    @DisplayName("Enrolled account: password -> MFA_VERIFY -> TOTP -> session without recovery codes")
    void shouldVerifyTotpForEnrolledAccount() throws Exception {
        String secret = TotpUtil.generateSecret();
        UserAccount user = createEnrolledUser("nurse_enrolled", "NURSE", secret);

        String mfaToken = read(login(user.getUsername(), SEED_PASSWORD)
                .andExpect(jsonPath("$.data.nextStep").value("MFA_VERIFY")), "$.data.mfaToken");

        mockMvc.perform(post("/api/v1/auth/mfa/verify")
                        .header("Authorization", "Bearer " + mfaToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + currentCode(secret) + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.role").value("NURSE"))
                .andExpect(jsonPath("$.data.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.data.recoveryCodes").doesNotExist())
                .andExpect(cookie().exists("refresh_token"));
    }

    @Test
    @DisplayName("Recovery code works once, then is rejected")
    void shouldAcceptRecoveryCodeOnlyOnce() throws Exception {
        UserAccount user = createEnrolledUser("tech_recovery", "PARACLINICAL_TECHNICIAN", TotpUtil.generateSecret());
        String recoveryCode = "ABCDE23456";
        user.setRecoveryCodeRemaining(1);
        userRepository.save(user);
        recoveryCodeRepository.save(com.hpms.entity.auth.MfaRecoveryCode.builder()
                .recoveryCodeId("mrc_" + UUID.randomUUID())
                .user(user)
                .codeHash(SecretTokenUtil.sha256Hex(recoveryCode))
                .build());

        String firstToken = read(login(user.getUsername(), SEED_PASSWORD), "$.data.mfaToken");
        mockMvc.perform(post("/api/v1/auth/mfa/recovery-verify")
                        .header("Authorization", "Bearer " + firstToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"recoveryCode\":\"abcde23456\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accessToken").isNotEmpty());
        assertThat(userRepository.findById(user.getUserId()).orElseThrow().getRecoveryCodeRemaining()).isZero();

        String secondToken = read(login(user.getUsername(), SEED_PASSWORD), "$.data.mfaToken");
        mockMvc.perform(post("/api/v1/auth/mfa/recovery-verify")
                        .header("Authorization", "Bearer " + secondToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"recoveryCode\":\"" + recoveryCode + "\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("AUTH_010"));
    }

    @Test
    @DisplayName("Staff code and patient code can be used instead of the username")
    void shouldLoginWithStaffCodeAndPatientCode() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);

        UserAccount staffUser = createUser("doctor_by_code", "DOCTOR", true);
        String staffCode = "stf_" + suffix;
        medicalStaffRepository.save(MedicalStaff.builder()
                .staffId(staffCode).account(staffUser).fullName("Test Doctor")
                .dateOfBirth(LocalDate.of(1980, 1, 1)).gender("MALE").phoneNumber("0900000000")
                .address("1 Test Street").role("DOCTOR").build());

        UserAccount patientUser = createUser("patient_by_code", "PATIENT", true);
        String patientCode = "pat_" + suffix;
        patientRepository.save(Patient.builder()
                .patientId(patientCode).fullName("Test Patient")
                .dateOfBirth(LocalDate.of(1990, 1, 1)).gender("FEMALE").phoneNumber("0900000001")
                .address("2 Test Street").emergencyContactName("Test Contact")
                .emergencyContactPhone("0900000002").user(patientUser).build());

        mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"identifier\":\"" + staffCode + "\",\"password\":\"" + SEED_PASSWORD + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.nextStep").value("MFA_SETUP"));
        login(patientCode, SEED_PASSWORD)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.nextStep").value("MFA_SETUP"));
    }

    @Test
    @DisplayName("Access token should point at its session and list the staff member's departments")
    void shouldBindAccessTokenToSessionAndDepartments() throws Exception {
        String secret = TotpUtil.generateSecret();
        UserAccount user = createEnrolledUser("doctor_departments", "DOCTOR", secret);
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        MedicalStaff staff = medicalStaffRepository.save(MedicalStaff.builder()
                .staffId("stf_" + suffix).account(user).fullName("Test Doctor")
                .dateOfBirth(LocalDate.of(1980, 1, 1)).gender("MALE").phoneNumber("0900000000")
                .address("1 Test Street").role("DOCTOR").build());
        String emergency = "DEP_E_" + suffix;
        String outpatient = "DEP_O_" + suffix;
        assignDepartments(staff, emergency, outpatient);

        String firstPayload = payloadOf(accessTokenAfterTotp(user.getUsername(), secret));
        String secondPayload = payloadOf(accessTokenAfterTotp(user.getUsername(), secret));

        String sid = JsonPath.read(firstPayload, "$.sid");
        assertThat(sessionRepository.findById(sid)).hasValueSatisfying(session -> {
            assertThat(session.getUser().getUserId()).isEqualTo(user.getUserId());
            assertThat(session.getFamilyId()).isEqualTo(session.getId());
        });
        List<String> departments = JsonPath.read(firstPayload, "$.khoaPhongIds");
        assertThat(departments).containsExactly(emergency, outpatient);
        String firstJti = JsonPath.read(firstPayload, "$.jti");
        assertThat(firstJti).isNotBlank();

        // every login is its own session, family and token
        String secondSid = JsonPath.read(secondPayload, "$.sid");
        String secondJti = JsonPath.read(secondPayload, "$.jti");
        assertThat(secondSid).isNotEqualTo(sid);
        assertThat(secondJti).isNotEqualTo(firstJti);
        assertThat(sessionRepository.findById(secondSid)).hasValueSatisfying(session ->
                assertThat(session.getFamilyId()).isEqualTo(secondSid));
    }

    @Test
    @DisplayName("Patient access token should carry an empty department list")
    void shouldGivePatientsNoDepartments() throws Exception {
        String secret = TotpUtil.generateSecret();
        UserAccount patient = createEnrolledUser("patient_departments", "PATIENT", secret);

        String payload = payloadOf(accessTokenAfterTotp(patient.getUsername(), secret));

        assertThat((String) JsonPath.read(payload, "$.role")).isEqualTo("PATIENT");
        assertThat((String) JsonPath.read(payload, "$.sid")).startsWith("ses_");
        assertThat((List<?>) JsonPath.read(payload, "$.khoaPhongIds")).isEmpty();
    }

    // ------------------------------------------------------------------
    // Failure paths
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Wrong password and unknown user get the same generic error")
    void shouldReturnGenericErrorForBadCredentials() throws Exception {
        UserAccount user = createUser("admin_generic", "ADMIN", true);

        String wrongPassword = login(user.getUsername(), "Wrong@123")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("AUTH_001"))
                .andReturn().getResponse().getContentAsString();
        String unknownUser = login("nobody_" + UUID.randomUUID(), "Wrong@123")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("AUTH_001"))
                .andReturn().getResponse().getContentAsString();

        assertThat((String) JsonPath.read(wrongPassword, "$.message"))
                .isEqualTo(JsonPath.read(unknownUser, "$.message"));
    }

    @Test
    @DisplayName("5 wrong passwords lock the account, even for the correct password")
    void shouldLockAfterFiveFailures() throws Exception {
        UserAccount user = createUser("patient_locked", "PATIENT", true);

        for (int i = 1; i <= 4; i++) {
            login(user.getUsername(), "Wrong@123").andExpect(status().isUnauthorized());
        }
        login(user.getUsername(), "Wrong@123")
                .andExpect(status().isLocked())
                .andExpect(jsonPath("$.errorCode").value("AUTH_002"));
        login(user.getUsername(), SEED_PASSWORD)
                .andExpect(status().isLocked())
                .andExpect(jsonPath("$.errorCode").value("AUTH_002"));

        assertThat(auditLogRepository.findAll()).anySatisfy(entry -> {
            assertThat(entry.getActionType()).isEqualTo("AUTO_LOCK");
            assertThat(entry.getTargetId()).isEqualTo(user.getUserId());
        });
    }

    @Test
    @DisplayName("Disabled account is rejected with 403")
    void shouldRejectDisabledAccount() throws Exception {
        UserAccount user = createUser("doctor_disabled", "DOCTOR", false);

        login(user.getUsername(), SEED_PASSWORD)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("AUTH_003"));
    }

    @Test
    @DisplayName("3 wrong OTP codes cancel the pending session")
    void shouldCancelSessionAfterThreeWrongOtps() throws Exception {
        UserAccount user = createEnrolledUser("doctor_otp", "DOCTOR", TotpUtil.generateSecret());
        String mfaToken = read(login(user.getUsername(), SEED_PASSWORD), "$.data.mfaToken");

        for (int i = 1; i <= 2; i++) {
            verifyCode(mfaToken, "000000")
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.errorCode").value("AUTH_005"));
        }
        verifyCode(mfaToken, "000000")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("AUTH_006"));
        verifyCode(mfaToken, "000000")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("AUTH_004"));
    }

    // ------------------------------------------------------------------
    // Token separation & validation
    // ------------------------------------------------------------------

    @Test
    @DisplayName("mfa_pending token cannot reach business endpoints; access token cannot reach MFA endpoints")
    void shouldSeparateTokenTypes() throws Exception {
        String secret = TotpUtil.generateSecret();
        UserAccount user = createEnrolledUser("admin_tokens", "ADMIN", secret);
        String mfaToken = read(login(user.getUsername(), SEED_PASSWORD), "$.data.mfaToken");

        mockMvc.perform(post("/api/v1/clinical/anything").header("Authorization", "Bearer " + mfaToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/other/anything").header("Authorization", "Bearer " + mfaToken))
                .andExpect(status().isForbidden());

        String accessToken = read(verifyCode(mfaToken, currentCode(secret)).andExpect(status().isOk()),
                "$.data.accessToken");
        mockMvc.perform(post("/api/v1/auth/mfa/verify").header("Authorization", "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"123456\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/clinical/anything").header("Authorization", "Bearer " + accessToken))
                .andExpect(status().isForbidden()); // ADMIN role is not DOCTOR/NURSE
    }

    @Test
    @DisplayName("Missing or forged bearer token is rejected with the standard 401 body")
    void shouldRejectMissingOrForgedToken() throws Exception {
        mockMvc.perform(post("/api/v1/auth/mfa/verify")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"123456\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.errorCode").value("SYS_008"));
        mockMvc.perform(post("/api/v1/auth/mfa/verify").header("Authorization", "Bearer not.a.jwt")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"123456\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("SYS_008"));
    }

    @Test
    @DisplayName("Invalid payloads are rejected with 400 validation errors")
    void shouldValidatePayloads() throws Exception {
        mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"doctor_john\",\"password\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("SYS_002"));

        UserAccount user = createEnrolledUser("doctor_validation", "DOCTOR", TotpUtil.generateSecret());
        String mfaToken = read(login(user.getUsername(), SEED_PASSWORD), "$.data.mfaToken");
        verifyCode(mfaToken, "12ab56")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("SYS_002"));
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private ResultActions login(String username, String password) throws Exception {
        return mockMvc.perform(post("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}"));
    }

    private ResultActions verifyCode(String mfaToken, String code) throws Exception {
        return mockMvc.perform(post("/api/v1/auth/mfa/verify")
                .header("Authorization", "Bearer " + mfaToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"" + code + "\"}"));
    }

    private String body(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request,
                        int expectedStatus) throws Exception {
        return mockMvc.perform(request).andExpect(status().is(expectedStatus))
                .andReturn().getResponse().getContentAsString();
    }

    /** Logs in with password then a fresh TOTP code and returns the access token. */
    private String accessTokenAfterTotp(String username, String secret) throws Exception {
        String mfaToken = read(login(username, SEED_PASSWORD), "$.data.mfaToken");
        return read(verifyCode(mfaToken, currentCode(secret)).andExpect(status().isOk()), "$.data.accessToken");
    }

    /** JSON payload of a JWT (the part between the two dots). */
    private static String payloadOf(String jwt) {
        return new String(Base64.getUrlDecoder().decode(jwt.split("\\.")[1]), StandardCharsets.UTF_8);
    }

    private void assignDepartments(MedicalStaff staff, String... departmentCodes) {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            for (String code : departmentCodes) {
                Department department = Department.builder()
                        .departmentCode(code).departmentName("Test " + code).departmentType("OUTPATIENT").build();
                entityManager.persist(department);
                entityManager.persist(StaffDepartment.builder()
                        .id("sd_" + UUID.randomUUID()).department(department).staff(staff).build());
            }
        });
    }

    private static String read(ResultActions result, String path) throws Exception {
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), path);
    }

    private static String currentCode(String secret) {
        return TotpUtil.generateCode(secret, Instant.now().getEpochSecond());
    }

    private UserAccount createUser(String username, String role, boolean active) {
        return userRepository.save(UserAccount.builder()
                .userId("usr_" + UUID.randomUUID())
                .username(username)
                .passwordHash(SEED_HASH)
                .role(role)
                .isActive(active)
                .build());
    }

    private UserAccount createEnrolledUser(String username, String role, String secret) {
        UserAccount user = createUser(username, role, true);
        user.setMfaEnrolled(true);
        user.setMfaSecretEncrypted(mfaCipher.encrypt(secret));
        return userRepository.save(user);
    }
}
