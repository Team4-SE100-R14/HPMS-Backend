package com.hpms.controller.account;

import com.hpms.entity.analytics.SystemAuditLog;
import com.hpms.entity.auth.UserAccount;
import com.hpms.entity.patient.Patient;
import com.hpms.enums.PiiField;
import com.hpms.repository.analytics.SystemAuditLogRepository;
import com.hpms.repository.auth.UserAccountRepository;
import com.hpms.repository.patient.PatientRepository;
import com.hpms.service.security.pii.PiiProtector;
import com.hpms.service.security.token.JwtTokenService;
import com.hpms.util.PasswordPolicy;
import com.hpms.util.TotpUtil;
import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Administrators looking after patients' logins, end to end over HTTP: the patient opens an account and signs in
 * for real, the administrator locks it or resets a credential, and the effect on the patient is checked.
 */
@SpringBootTest
@AutoConfigureMockMvc
class AdminPatientAccountIntegrationTest {

    private static final LocalDate DATE_OF_BIRTH = LocalDate.of(1995, 7, 4);
    private static final String PASSWORD = "Patient#Pass123";

    @Autowired private MockMvc mockMvc;
    @Autowired private JwtTokenService jwtTokenService;
    @Autowired private PiiProtector protector;
    @Autowired private PatientRepository patientRepository;
    @Autowired private UserAccountRepository userRepository;
    @Autowired private SystemAuditLogRepository auditLogRepository;

    /** A patient's session: tokens plus the TOTP secret the patient enrolled. */
    private record Session(String access, String refresh, String secret, boolean mustChangePassword) {
    }

    // ------------------------------------------------------------------
    // Lock and unlock
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Locking a patient ends their session at once, blocks sign-in, and unlocking restores it")
    void locksAndUnlocks() throws Exception {
        String adminToken = adminToken();
        String code = registeredPatient();
        Session session = firstLogin(code, PASSWORD);

        adminPost(adminToken, code, "lock", "{\"reason\":\"Nghi ngờ lộ mật khẩu, đã báo quầy tiếp đón\"}")
                .andExpect(status().isOk());

        mockMvc.perform(withBearer(get("/api/v1/some-resource"), session.access())).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/auth/refresh").cookie(new Cookie("refresh_token", session.refresh())))
                .andExpect(status().isUnauthorized());
        login(code, PASSWORD).andExpect(status().isForbidden()).andExpect(jsonPath("$.errorCode").value("AUTH_003"));
        detail(adminToken, code).andExpect(jsonPath("$.data.status").value("LOCKED"));
        assertThat(audits(code, "LOCK")).singleElement().satisfies(entry -> {
            assertThat(entry.getDataEntity()).isEqualTo("patient_account");
            assertThat(entry.getOutcome()).isEqualTo("SUCCESS");
            assertThat(entry.getChangeDiff()).contains("Nghi ngờ lộ mật khẩu");
        });

        adminPost(adminToken, code, "lock", "{\"reason\":\"lần hai\"}")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value("ACC_007"));

        adminPost(adminToken, code, "unlock", null).andExpect(status().isOk());
        login(code, PASSWORD).andExpect(status().isOk()).andExpect(jsonPath("$.data.nextStep").value("MFA_VERIFY"));
        detail(adminToken, code).andExpect(jsonPath("$.data.status").value("ACTIVE"));
        adminPost(adminToken, code, "unlock", null)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value("ACC_008"));
    }

    @Test
    @DisplayName("Locking needs a reason")
    void lockNeedsAReason() throws Exception {
        String adminToken = adminToken();
        String code = registeredPatient();

        adminPost(adminToken, code, "lock", "{\"reason\":\"   \"}").andExpect(status().isBadRequest());
        adminPost(adminToken, code, "lock", "{}").andExpect(status().isBadRequest());
        detail(adminToken, code).andExpect(jsonPath("$.data.status").value("ACTIVE"));
    }

    // ------------------------------------------------------------------
    // Credential resets
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Resetting the password gives a one-time password, kills the old one and the old sessions")
    void resetsThePassword() throws Exception {
        String adminToken = adminToken();
        String code = registeredPatient();
        Session session = firstLogin(code, PASSWORD);

        MvcResult reset = adminPost(adminToken, code, "reset-password", null)
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.patientCode").value(code))
                .andReturn();
        String temporaryPassword = JsonPath.read(reset.getResponse().getContentAsString(), "$.data.temporaryPassword");
        assertThat(PasswordPolicy.isValid(temporaryPassword)).isTrue();
        assertThat(reset.getResponse().getContentAsString()).doesNotContain(PASSWORD);

        mockMvc.perform(withBearer(get("/api/v1/some-resource"), session.access())).andExpect(status().isUnauthorized());
        login(code, PASSWORD).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.errorCode").value("AUTH_001"));

        Session restricted = loginWithTotp(code, temporaryPassword, session.secret());
        assertThat(restricted.mustChangePassword()).isTrue();
        mockMvc.perform(withBearer(get("/api/v1/patient/health-record"), restricted.access()))
                .andExpect(status().isForbidden());
        detail(adminToken, code).andExpect(jsonPath("$.data.mustChangePassword").value(true));
        assertThat(audits(code, "UPDATE")).anySatisfy(entry -> {
            assertThat(entry.getChangeDiff()).contains("resetPassword");
            assertThat(entry.getChangeDiff()).doesNotContain(temporaryPassword);
        });
    }

    @Test
    @DisplayName("Resetting the password lifts the lockout from failed sign-ins, so the temporary password works at once")
    void resetPasswordLiftsTheLoginLockout() throws Exception {
        String adminToken = adminToken();
        String code = registeredPatient();

        // A patient who forgot the password has typically just failed several times
        for (int i = 0; i < 4; i++) {
            login(code, "Wrong@Pass999").andExpect(status().isUnauthorized());
        }
        login(code, "Wrong@Pass999").andExpect(status().isLocked()).andExpect(jsonPath("$.errorCode").value("AUTH_002"));
        // Locked out even with the right password
        login(code, PASSWORD).andExpect(status().isLocked());

        String temporaryPassword = JsonPath.read(adminPost(adminToken, code, "reset-password", null)
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.data.temporaryPassword");

        login(code, temporaryPassword).andExpect(status().isOk()).andExpect(jsonPath("$.data.nextStep").value("MFA_SETUP"));
    }

    @Test
    @DisplayName("Resetting MFA makes the patient enrol again, and needs a justification of 10 characters")
    void resetsMfa() throws Exception {
        String adminToken = adminToken();
        String code = registeredPatient();
        Session session = firstLogin(code, PASSWORD);
        detail(adminToken, code).andExpect(jsonPath("$.data.mfaEnrolled").value(true))
                .andExpect(jsonPath("$.data.recoveryCodesRemaining").value(8));

        adminPost(adminToken, code, "reset-mfa", "{\"reason\":\"ngắn\"}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorCode").value("ACC_011"));
        adminPost(adminToken, code, "reset-mfa", "{\"reason\":\"Bệnh nhân mất điện thoại, đã xác minh tại quầy\"}")
                .andExpect(status().isOk());

        mockMvc.perform(withBearer(get("/api/v1/some-resource"), session.access())).andExpect(status().isUnauthorized());
        detail(adminToken, code).andExpect(jsonPath("$.data.mfaEnrolled").value(false))
                .andExpect(jsonPath("$.data.recoveryCodesRemaining").value(0));
        login(code, PASSWORD).andExpect(status().isOk()).andExpect(jsonPath("$.data.nextStep").value("MFA_SETUP"));
        assertThat(audits(code, "RESET_MFA")).singleElement().satisfies(entry -> {
            assertThat(entry.getOutcome()).isEqualTo("SUCCESS");
            assertThat(entry.getChangeDiff()).contains("mất điện thoại");
        });
    }

    // ------------------------------------------------------------------
    // Edge cases and access
    // ------------------------------------------------------------------

    @Test
    @DisplayName("A patient who has not opened a login is reported as such and cannot be locked or reset")
    void patientWithoutAccount() throws Exception {
        String adminToken = adminToken();
        String code = newRecord().code();

        detail(adminToken, code).andExpect(jsonPath("$.data.status").value("NO_ACCOUNT"))
                .andExpect(jsonPath("$.data.patientCode").value(code));
        for (String action : List.of("unlock", "reset-password")) {
            adminPost(adminToken, code, action, null)
                    .andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value("ACC_015"));
        }
        adminPost(adminToken, code, "lock", "{\"reason\":\"thử\"}")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value("ACC_015"));
        adminPost(adminToken, code, "reset-mfa", "{\"reason\":\"không có tài khoản\"}")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value("ACC_015"));
    }

    @Test
    @DisplayName("An unknown patient is a 404")
    void unknownPatient() throws Exception {
        String adminToken = adminToken();

        mockMvc.perform(withBearer(get("/api/v1/admin/patient-accounts/BN-00-00000000"), adminToken))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.errorCode").value("PAT_001"));
        adminPost(adminToken, "BN-00-00000000", "reset-password", null).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Only administrators may manage patient logins, patients themselves included")
    void requiresAdminRole() throws Exception {
        String code = registeredPatient();
        Session patient = firstLogin(code, PASSWORD);
        String doctorToken = tokenFor("DOCTOR");

        for (String token : List.of(patient.access(), doctorToken)) {
            mockMvc.perform(withBearer(get("/api/v1/admin/patient-accounts/" + code), token))
                    .andExpect(status().isForbidden());
            adminPost(token, code, "reset-password", null).andExpect(status().isForbidden());
            adminPost(token, code, "lock", "{\"reason\":\"không được phép\"}").andExpect(status().isForbidden());
        }
        mockMvc.perform(get("/api/v1/admin/patient-accounts/" + code)).andExpect(status().isUnauthorized());
        assertThat(userRepository.findByUsername(code).orElseThrow().getIsActive()).isTrue();
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private record Record(String code, String citizenId) {
    }

    private static MockHttpServletRequestBuilder withBearer(MockHttpServletRequestBuilder request, String token) {
        return request.header("Authorization", "Bearer " + token);
    }

    private ResultActions adminPost(String token, String code, String action, String body) throws Exception {
        MockHttpServletRequestBuilder request = withBearer(post("/api/v1/admin/patient-accounts/" + code + "/" + action), token);
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        return mockMvc.perform(request);
    }

    private ResultActions detail(String token, String code) throws Exception {
        return mockMvc.perform(withBearer(get("/api/v1/admin/patient-accounts/" + code), token))
                .andExpect(status().isOk());
    }

    private String adminToken() {
        return tokenFor("ADMIN");
    }

    private String tokenFor(String role) {
        UserAccount user = userRepository.save(UserAccount.builder().userId("usr_" + UUID.randomUUID())
                .username("u_" + UUID.randomUUID().toString().substring(0, 12)).passwordHash("not-used")
                .role(role).isActive(true).build());
        return jwtTokenService.issueAccessToken(user.getUserId(), role, "ses_" + UUID.randomUUID(), List.of());
    }

    /** A reception-created record, as intake must store it: citizen id encrypted with its blind index. */
    private Record newRecord() {
        String code = "BN-26-" + digits(8);
        String citizenId = "079" + digits(9);
        patientRepository.save(Patient.builder()
                .patientId(code).fullName("Test Patient").dateOfBirth(DATE_OF_BIRTH).gender("FEMALE")
                .citizenId(protector.protect(PiiField.CITIZEN_ID, citizenId).ciphertext())
                .citizenIdHash(protector.searchHash(PiiField.CITIZEN_ID, citizenId))
                .phoneNumber(protector.protect(PiiField.PHONE_NUMBER, "0" + digits(9)).ciphertext())
                .address("2 Test Street").emergencyContactName("Contact")
                .emergencyContactPhone(protector.protect(PiiField.EMERGENCY_CONTACT_PHONE, "0" + digits(9)).ciphertext())
                .build());
        return new Record(code, citizenId);
    }

    /** A record whose patient has opened a login through the public self-registration endpoint. */
    private String registeredPatient() throws Exception {
        Record record = newRecord();
        mockMvc.perform(post("/api/v1/public/patient-accounts")
                        .with(request -> {
                            request.setRemoteAddr("198.51.100.7-" + UUID.randomUUID());
                            return request;
                        })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"patientCode\":\"" + record.code() + "\",\"citizenId\":\"" + record.citizenId()
                                + "\",\"dateOfBirth\":\"" + DATE_OF_BIRTH + "\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isCreated());
        return record.code();
    }

    private ResultActions login(String username, String password) throws Exception {
        return mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}"));
    }

    /** Password, then the mandatory first-time MFA enrolment. */
    private Session firstLogin(String username, String password) throws Exception {
        String mfaToken = JsonPath.read(login(username, password).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.nextStep").value("MFA_SETUP"))
                .andReturn().getResponse().getContentAsString(), "$.data.mfaToken");
        String secret = JsonPath.read(mockMvc.perform(withBearer(post("/api/v1/auth/mfa/setup"), mfaToken))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.data.secret");
        MvcResult confirmed = mockMvc.perform(withBearer(post("/api/v1/auth/mfa/setup/confirm"), mfaToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"" + code(secret) + "\"}"))
                .andExpect(status().isOk()).andReturn();
        return session(confirmed, secret);
    }

    /** Password, then a TOTP code, for an account that has already enrolled. */
    private Session loginWithTotp(String username, String password, String secret) throws Exception {
        String mfaToken = JsonPath.read(login(username, password).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.nextStep").value("MFA_VERIFY"))
                .andReturn().getResponse().getContentAsString(), "$.data.mfaToken");
        MvcResult verified = mockMvc.perform(withBearer(post("/api/v1/auth/mfa/verify"), mfaToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"" + code(secret) + "\"}"))
                .andExpect(status().isOk()).andReturn();
        return session(verified, secret);
    }

    private static Session session(MvcResult result, String secret) throws Exception {
        String json = result.getResponse().getContentAsString();
        return new Session(JsonPath.read(json, "$.data.accessToken"),
                result.getResponse().getCookie("refresh_token").getValue(), secret,
                JsonPath.read(json, "$.data.mustChangePassword"));
    }

    private List<SystemAuditLog> audits(String code, String action) {
        return auditLogRepository.findAll().stream()
                .filter(entry -> action.equals(entry.getActionType()) && code.equals(entry.getTargetId()))
                .toList();
    }

    private static String code(String secret) {
        return TotpUtil.generateCode(secret, Instant.now().getEpochSecond());
    }

    private static String digits(int length) {
        StringBuilder digits = new StringBuilder();
        for (int i = 0; i < length; i++) {
            digits.append(ThreadLocalRandom.current().nextInt(10));
        }
        return digits.toString();
    }
}
