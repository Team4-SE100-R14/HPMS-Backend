package com.hpms.controller.auth;

import com.hpms.entity.auth.Department;
import com.hpms.entity.auth.UserAccount;
import com.hpms.repository.auth.DepartmentRepository;
import com.hpms.repository.auth.UserAccountRepository;
import com.hpms.service.security.token.JwtTokenService;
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
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The temporary-password lifecycle through the real HTTP endpoints: an administrator creates an account, the
 * user signs in (password, MFA enrolment), is held to changing the password, and then signs in normally.
 */
@SpringBootTest
@AutoConfigureMockMvc
class PasswordChangeIntegrationTest {

    private static final String NEW_PASSWORD = "Brand#New456";

    @Autowired private MockMvc mockMvc;
    @Autowired private JwtTokenService jwtTokenService;
    @Autowired private UserAccountRepository userRepository;
    @Autowired private DepartmentRepository departmentRepository;

    /** A session as the client sees it: access token, refresh cookie and the user's TOTP secret. */
    private record Session(String access, String refresh, String secret, boolean mustChangePassword) {
    }

    // ------------------------------------------------------------------
    // The whole lifecycle
    // ------------------------------------------------------------------

    @Test
    @DisplayName("A new account is held to changing its temporary password, then signs in normally")
    void temporaryPasswordLifecycle() throws Exception {
        String adminToken = adminToken();
        NewAccount account = createStaff(adminToken, "DOCTOR");

        // First login: password, then mandatory MFA enrolment. The session is restricted.
        Session restricted = firstLogin(account.staffId(), account.temporaryPassword());
        assertThat(restricted.mustChangePassword()).isTrue();

        // Whatever the role would allow, a restricted token reaches nothing but change-password and logout
        for (String path : List.of("/api/v1/clinical/encounters", "/api/v1/some-resource", "/api/v1/admin/staff-accounts",
                "/api/v1/patients/pat_1/unmask")) {
            mockMvc.perform(withBearer(post(path), restricted.access())
                            .contentType(MediaType.APPLICATION_JSON).content("{\"attribute\":\"CITIZEN_ID\"}"))
                    .andExpect(status().isForbidden());
            mockMvc.perform(withBearer(get(path), restricted.access())).andExpect(status().isForbidden());
        }

        // Refreshing does not lift the restriction
        MvcResult refreshed = mockMvc.perform(post("/api/v1/auth/refresh").cookie(new Cookie("refresh_token", restricted.refresh())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.mustChangePassword").value(true)).andReturn();
        String refreshedCookie = refreshed.getResponse().getCookie("refresh_token").getValue();
        String refreshedAccess = JsonPath.read(refreshed.getResponse().getContentAsString(), "$.data.accessToken");

        // Bad attempts
        changePassword(refreshedAccess, "Wrong@Pass999", NEW_PASSWORD).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("AUTH_012"));
        changePassword(refreshedAccess, account.temporaryPassword(), "weak").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("SYS_002"));
        changePassword(refreshedAccess, account.temporaryPassword(), account.temporaryPassword())
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorCode").value("AUTH_013"));

        // The change itself ends every session and clears the cookie
        changePassword(refreshedAccess, account.temporaryPassword(), NEW_PASSWORD)
                .andExpect(status().isOk()).andExpect(cookie().maxAge("refresh_token", 0));
        mockMvc.perform(withBearer(get("/api/v1/some-resource"), refreshedAccess)).andExpect(status().isUnauthorized());
        mockMvc.perform(withBearer(post("/api/v1/auth/change-password"), refreshedAccess)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"" + NEW_PASSWORD + "\",\"newPassword\":\"Another#One789\"}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/auth/refresh").cookie(new Cookie("refresh_token", refreshedCookie)))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/auth/refresh").cookie(new Cookie("refresh_token", restricted.refresh())))
                .andExpect(status().isUnauthorized());

        // The temporary password is dead; the new one works and gives a normal session
        login(account.staffId(), account.temporaryPassword()).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("AUTH_001"));
        Session normal = loginWithTotp(account.staffId(), NEW_PASSWORD, restricted.secret());
        assertThat(normal.mustChangePassword()).isFalse();
        assertThat(statusWith(normal.access(), "/api/v1/clinical/encounters")).isNotIn(401, 403);
    }

    @Test
    @DisplayName("A restricted session can still log out")
    void restrictedSessionCanLogOut() throws Exception {
        NewAccount account = createStaff(adminToken(), "NURSE");
        Session restricted = firstLogin(account.staffId(), account.temporaryPassword());

        mockMvc.perform(withBearer(post("/api/v1/auth/logout"), restricted.access())).andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/auth/refresh").cookie(new Cookie("refresh_token", restricted.refresh())))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("An administrator's password reset puts a working user back under the restriction")
    void adminResetRestrictsAgain() throws Exception {
        String adminToken = adminToken();
        NewAccount account = createStaff(adminToken, "DOCTOR");
        Session first = firstLogin(account.staffId(), account.temporaryPassword());
        changePassword(first.access(), account.temporaryPassword(), NEW_PASSWORD).andExpect(status().isOk());
        Session normal = loginWithTotp(account.staffId(), NEW_PASSWORD, first.secret());
        assertThat(normal.mustChangePassword()).isFalse();

        MvcResult reset = mockMvc.perform(withBearer(post("/api/v1/admin/staff-accounts/" + account.staffId() + "/reset-password"),
                adminToken)).andExpect(status().isOk()).andReturn();
        String newTemporary = JsonPath.read(reset.getResponse().getContentAsString(), "$.data.temporaryPassword");

        mockMvc.perform(withBearer(get("/api/v1/some-resource"), normal.access())).andExpect(status().isUnauthorized());
        Session restricted = loginWithTotp(account.staffId(), newTemporary, first.secret());
        assertThat(restricted.mustChangePassword()).isTrue();
        assertThat(statusWith(restricted.access(), "/api/v1/clinical/encounters")).isEqualTo(403);
    }

    @Test
    @DisplayName("Guessing the current password is limited like guessing at login")
    void wrongCurrentPasswordsLockTheAccount() throws Exception {
        NewAccount account = createStaff(adminToken(), "NURSE");
        Session restricted = firstLogin(account.staffId(), account.temporaryPassword());

        for (int i = 0; i < 4; i++) {
            changePassword(restricted.access(), "Wrong@Pass999", NEW_PASSWORD).andExpect(status().isBadRequest());
        }
        changePassword(restricted.access(), "Wrong@Pass999", NEW_PASSWORD)
                .andExpect(status().isLocked()).andExpect(jsonPath("$.errorCode").value("AUTH_002"));
        changePassword(restricted.access(), account.temporaryPassword(), NEW_PASSWORD)
                .andExpect(status().isLocked());
    }

    @Test
    @DisplayName("Changing the password needs a signed-in user")
    void requiresAuthentication() throws Exception {
        mockMvc.perform(post("/api/v1/auth/change-password").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"a\",\"newPassword\":\"Brand#New456\"}"))
                .andExpect(status().isUnauthorized());
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private record NewAccount(String staffId, String temporaryPassword) {
    }

    private static MockHttpServletRequestBuilder withBearer(MockHttpServletRequestBuilder request, String token) {
        return request.header("Authorization", "Bearer " + token);
    }

    private String adminToken() {
        UserAccount admin = userRepository.save(UserAccount.builder().userId("usr_" + UUID.randomUUID())
                .username("u_" + UUID.randomUUID().toString().substring(0, 12)).passwordHash("not-used")
                .role("ADMIN").isActive(true).build());
        return jwtTokenService.issueAccessToken(admin.getUserId(), "ADMIN", "ses_" + UUID.randomUUID(), List.of());
    }

    private NewAccount createStaff(String adminToken, String role) throws Exception {
        String department = "DEP_P_" + UUID.randomUUID().toString().substring(0, 8);
        departmentRepository.save(Department.builder().departmentCode(department).departmentName("Test")
                .departmentType("OUTPATIENT").build());
        String body = "{\"fullName\":\"Nguyễn Văn Thử\",\"dateOfBirth\":\"1990-02-02\",\"gender\":\"MALE\","
                + "\"phoneNumber\":\"0" + digits(9) + "\",\"address\":\"1 Lê Lợi\",\"role\":\"" + role
                + "\",\"departmentCodes\":[\"" + department + "\"]}";
        MvcResult created = mockMvc.perform(withBearer(post("/api/v1/admin/staff-accounts"), adminToken)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn();
        String json = created.getResponse().getContentAsString();
        return new NewAccount(JsonPath.read(json, "$.data.account.staffId"), JsonPath.read(json, "$.data.temporaryPassword"));
    }

    private static String digits(int length) {
        StringBuilder digits = new StringBuilder();
        for (int i = 0; i < length; i++) {
            digits.append(ThreadLocalRandom.current().nextInt(10));
        }
        return digits.toString();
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

    private ResultActions changePassword(String accessToken, String current, String next) throws Exception {
        return mockMvc.perform(withBearer(post("/api/v1/auth/change-password"), accessToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"currentPassword\":\"" + current + "\",\"newPassword\":\"" + next + "\"}"));
    }

    private int statusWith(String accessToken, String path) throws Exception {
        return mockMvc.perform(withBearer(get(path), accessToken)).andReturn().getResponse().getStatus();
    }

    private static String code(String secret) {
        return TotpUtil.generateCode(secret, Instant.now().getEpochSecond());
    }
}
