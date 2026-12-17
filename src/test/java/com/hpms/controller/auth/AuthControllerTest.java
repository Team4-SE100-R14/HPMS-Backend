package com.hpms.controller.auth;

import com.hpms.config.AuthProperties;
import com.hpms.dto.request.auth.LoginRequest;
import com.hpms.dto.response.auth.AuthTokenResponse;
import com.hpms.dto.response.auth.LoginResponse;
import com.hpms.enums.LoginAudience;
import com.hpms.dto.response.auth.MfaSetupResponse;
import com.hpms.enums.MfaStep;
import com.hpms.enums.Role;
import com.hpms.exception.AppException;
import com.hpms.exception.AuthErrorCode;
import com.hpms.service.auth.AuthService;
import com.hpms.service.auth.IssuedTokens;
import com.hpms.service.auth.PasswordService;
import com.hpms.service.auth.SessionService;
import com.hpms.support.ControllerSliceTest;
import com.hpms.support.TestTokens;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockCookie;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Duration;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ControllerSliceTest(AuthController.class)
@Import(AuthControllerTest.Properties.class)
class AuthControllerTest {

    private static final String BASE = "/api/v1/auth";
    private static final IssuedTokens TOKENS = new IssuedTokens(
            new AuthTokenResponse("access.jwt", "Bearer", 900, "DOCTOR", null), "refresh-value", Duration.ofDays(7));

    /** The cookie settings the controller reads; the application's own configuration class is not loaded here. */
    @TestConfiguration(proxyBeanMethods = false)
    static class Properties {
        @Bean
        AuthProperties authProperties() {
            return new AuthProperties("unused", "unused", true);
        }
    }

    @Autowired private MockMvc mockMvc;
    @MockitoBean private AuthService authService;
    @MockitoBean private SessionService sessionService;
    @MockitoBean private PasswordService passwordService;

    // ------------------------------------------------------------------
    // Login
    // ------------------------------------------------------------------

    private static final String STAFF_LOGIN = BASE + "/staff/login";
    private static final String PATIENT_LOGIN = BASE + "/patient/login";

    @Test
    @DisplayName("Each login route needs no token, accepts either name for the identifier, forbids caching, "
            + "and hands the service the group of its route")
    void login() throws Exception {
        when(authService.login(any(LoginAudience.class), any(LoginRequest.class)))
                .thenReturn(new LoginResponse(MfaStep.MFA_VERIFY, "mfa.jwt", 600));

        for (String route : new String[] {STAFF_LOGIN, PATIENT_LOGIN}) {
            for (String body : new String[] {"{\"identifier\":\"NV-26-0001\",\"password\":\"x\"}",
                    "{\"username\":\"NV-26-0001\",\"password\":\"x\"}"}) {
                mockMvc.perform(post(route).contentType(MediaType.APPLICATION_JSON).content(body))
                        .andExpect(status().isOk())
                        .andExpect(header().string("Cache-Control", "no-store"))
                        .andExpect(jsonPath("$.data.nextStep").value("MFA_VERIFY"))
                        .andExpect(jsonPath("$.data.mfaToken").value("mfa.jwt"));
            }
        }
        verify(authService, org.mockito.Mockito.times(2))
                .login(LoginAudience.STAFF, new LoginRequest("NV-26-0001", "x"));
        verify(authService, org.mockito.Mockito.times(2))
                .login(LoginAudience.PATIENT, new LoginRequest("NV-26-0001", "x"));
    }

    @Test
    @DisplayName("Login with missing or oversized credentials should be a 400 at either route")
    void loginValidation() throws Exception {
        for (String route : new String[] {STAFF_LOGIN, PATIENT_LOGIN}) {
            for (String body : new String[] {"{}", "{\"identifier\":\"\",\"password\":\"x\"}",
                    "{\"identifier\":\"a\"}", "{\"identifier\":\"" + "a".repeat(51) + "\",\"password\":\"x\"}"}) {
                mockMvc.perform(post(route).contentType(MediaType.APPLICATION_JSON).content(body))
                        .andExpect(status().isBadRequest());
            }
        }
        verifyNoInteractions(authService);
    }

    @Test
    @DisplayName("Invalid credentials from the service should be a 401 with the auth error code at either route")
    void loginRefused() throws Exception {
        when(authService.login(any(), any())).thenThrow(new AppException(AuthErrorCode.INVALID_CREDENTIALS));

        for (String route : new String[] {STAFF_LOGIN, PATIENT_LOGIN}) {
            mockMvc.perform(post(route).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"identifier\":\"a\",\"password\":\"b\"}"))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.errorCode").value("AUTH_001"));
        }
    }

    @Test
    @DisplayName("The one login route of before is gone: it is no longer public and never reaches the service")
    void oldLoginRouteIsGone() throws Exception {
        mockMvc.perform(post(BASE + "/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"identifier\":\"a\",\"password\":\"b\"}"))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(authService);
    }

    // ------------------------------------------------------------------
    // Second factor
    // ------------------------------------------------------------------

    @Test
    @DisplayName("MFA setup should need the pending-login token and pass its user and id to the service")
    void mfaSetup() throws Exception {
        when(authService.beginMfaSetup(anyString(), anyString()))
                .thenReturn(new MfaSetupResponse("SECRET", "otpauth://totp/x", 600));

        mockMvc.perform(post(BASE + "/mfa/setup").with(TestTokens.mfaPending()))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.secret").value("SECRET"));

        verify(authService).beginMfaSetup(TestTokens.USER_ID, TestTokens.TOKEN_ID);
    }

    @Test
    @DisplayName("The MFA routes should refuse a full access token and an anonymous caller")
    void mfaRoutesNeedThePendingToken() throws Exception {
        for (String path : new String[] {"/mfa/setup", "/mfa/setup/confirm", "/mfa/verify", "/mfa/recovery-verify"}) {
            mockMvc.perform(post(BASE + path).with(TestTokens.access(Role.DOCTOR))
                            .contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"123456\"}"))
                    .andExpect(status().isForbidden());
            mockMvc.perform(post(BASE + path).contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"123456\"}"))
                    .andExpect(status().isUnauthorized());
        }
        verifyNoInteractions(authService);
    }

    @Test
    @DisplayName("A correct code should return the tokens and set the refresh cookie")
    void verifyMfa() throws Exception {
        when(authService.verifyMfa(anyString(), anyString(), anyString())).thenReturn(TOKENS);

        mockMvc.perform(post(BASE + "/mfa/verify").with(TestTokens.mfaPending())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"123456\"}"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.accessToken").value("access.jwt"))
                .andExpect(jsonPath("$.data.refreshToken").doesNotExist())
                .andExpect(header().string("Set-Cookie", org.hamcrest.Matchers.allOf(
                        org.hamcrest.Matchers.startsWith("refresh_token=refresh-value"),
                        org.hamcrest.Matchers.containsString("HttpOnly"),
                        org.hamcrest.Matchers.containsString("Secure"),
                        org.hamcrest.Matchers.containsString("SameSite=Strict"),
                        org.hamcrest.Matchers.containsString("Path=/api/v1/auth"),
                        org.hamcrest.Matchers.containsString("Max-Age=604800"))));

        verify(authService).verifyMfa(TestTokens.USER_ID, TestTokens.TOKEN_ID, "123456");
    }

    @Test
    @DisplayName("Confirming the setup and using a recovery code should return tokens too")
    void confirmAndRecovery() throws Exception {
        when(authService.confirmMfaSetup(anyString(), anyString(), anyString())).thenReturn(TOKENS);
        when(authService.verifyRecoveryCode(anyString(), anyString(), anyString())).thenReturn(TOKENS);

        mockMvc.perform(post(BASE + "/mfa/setup/confirm").with(TestTokens.mfaPending())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"123456\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.accessToken").value("access.jwt"));
        mockMvc.perform(post(BASE + "/mfa/recovery-verify").with(TestTokens.mfaPending())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"recoveryCode\":\"ABCDE23456\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.accessToken").value("access.jwt"));

        verify(authService).confirmMfaSetup(TestTokens.USER_ID, TestTokens.TOKEN_ID, "123456");
        verify(authService).verifyRecoveryCode(TestTokens.USER_ID, TestTokens.TOKEN_ID, "ABCDE23456");
    }

    @Test
    @DisplayName("A code of the wrong shape should be a 400 and never reach the service")
    void mfaValidation() throws Exception {
        for (String body : new String[] {"{}", "{\"code\":\"12345\"}", "{\"code\":\"abcdef\"}"}) {
            mockMvc.perform(post(BASE + "/mfa/verify").with(TestTokens.mfaPending())
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
        }
        for (String body : new String[] {"{}", "{\"recoveryCode\":\"short\"}", "{\"recoveryCode\":\"ABCDE2345!\"}"}) {
            mockMvc.perform(post(BASE + "/mfa/recovery-verify").with(TestTokens.mfaPending())
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
        }
        verifyNoInteractions(authService);
    }

    // ------------------------------------------------------------------
    // Refresh and logout
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Refresh should work with the cookie alone and rotate the cookie")
    void refresh() throws Exception {
        when(sessionService.refresh("old-refresh")).thenReturn(TOKENS);

        mockMvc.perform(post(BASE + "/refresh").cookie(new MockCookie("refresh_token", "old-refresh")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accessToken").value("access.jwt"))
                .andExpect(header().string("Set-Cookie", org.hamcrest.Matchers.startsWith("refresh_token=refresh-value")));
    }

    @Test
    @DisplayName("Refresh without a cookie should still reach the service, which refuses it")
    void refreshWithoutCookie() throws Exception {
        when(sessionService.refresh(any())).thenThrow(new AppException(AuthErrorCode.REFRESH_TOKEN_INVALID));

        mockMvc.perform(post(BASE + "/refresh"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("AUTH_011"));

        verify(sessionService).refresh(null);
    }

    @Test
    @DisplayName("Logout should end the caller's session and clear the cookie")
    void logout() throws Exception {
        mockMvc.perform(post(BASE + "/logout").with(TestTokens.access(Role.DOCTOR)))
                .andExpect(status().isOk())
                .andExpect(header().string("Set-Cookie", org.hamcrest.Matchers.allOf(
                        org.hamcrest.Matchers.startsWith("refresh_token=;"),
                        org.hamcrest.Matchers.containsString("Max-Age=0"))));

        verify(sessionService).logout(TestTokens.USER_ID, TestTokens.SESSION_ID, false);
    }

    @Test
    @DisplayName("Logout without an access token should use the refresh cookie and clear it")
    void logoutWithRefreshCookie() throws Exception {
        mockMvc.perform(post(BASE + "/logout").cookie(new MockCookie("refresh_token", "old-refresh")))
                .andExpect(status().isOk())
                .andExpect(header().string("Set-Cookie", org.hamcrest.Matchers.containsString("Max-Age=0")));

        verify(sessionService).logoutByRefreshToken("old-refresh", false);
    }

    @Test
    @DisplayName("Logout with allDevices should end every session")
    void logoutAllDevices() throws Exception {
        mockMvc.perform(post(BASE + "/logout").with(TestTokens.access(Role.DOCTOR))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"allDevices\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Đã đăng xuất khỏi tất cả thiết bị"));

        verify(sessionService).logout(TestTokens.USER_ID, TestTokens.SESSION_ID, true);
    }

    @Test
    @DisplayName("Logout should be open to a user who must still change a temporary password, but not to anyone else")
    void logoutAccess() throws Exception {
        mockMvc.perform(post(BASE + "/logout").with(TestTokens.passwordChangeOnly(Role.DOCTOR)))
                .andExpect(status().isOk());
        doThrow(new AppException(AuthErrorCode.REFRESH_TOKEN_INVALID))
                .when(sessionService).logoutByRefreshToken(null, false);
        mockMvc.perform(post(BASE + "/logout")).andExpect(status().isUnauthorized());
        mockMvc.perform(post(BASE + "/logout").with(TestTokens.mfaPending())).andExpect(status().isForbidden());
    }

    // ------------------------------------------------------------------
    // Change password
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Change password should accept an access token and the restricted token, and clear the cookie")
    void changePassword() throws Exception {
        String body = "{\"currentPassword\":\"Tmp#Password12345\",\"newPassword\":\"Patient#Pass123\"}";

        for (var token : new org.springframework.test.web.servlet.request.RequestPostProcessor[] {
                TestTokens.access(Role.DOCTOR), TestTokens.passwordChangeOnly(Role.DOCTOR)}) {
            mockMvc.perform(post(BASE + "/change-password").with(token)
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isOk())
                    .andExpect(header().string("Set-Cookie", org.hamcrest.Matchers.containsString("Max-Age=0")));
        }
        verify(passwordService, org.mockito.Mockito.times(2))
                .changePassword(TestTokens.USER_ID, "Tmp#Password12345", "Patient#Pass123");
    }

    @Test
    @DisplayName("A weak or missing password should be a 400, and a pending-login token should be refused")
    void changePasswordRefusals() throws Exception {
        for (String body : new String[] {"{}", "{\"currentPassword\":\"x\",\"newPassword\":\"weak\"}",
                "{\"currentPassword\":\"\",\"newPassword\":\"Patient#Pass123\"}"}) {
            mockMvc.perform(post(BASE + "/change-password").with(TestTokens.access(Role.DOCTOR))
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
        }
        mockMvc.perform(post(BASE + "/change-password").with(TestTokens.mfaPending())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"x\",\"newPassword\":\"Patient#Pass123\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(BASE + "/change-password").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"x\",\"newPassword\":\"Patient#Pass123\"}"))
                .andExpect(status().isUnauthorized());

        verify(passwordService, never()).changePassword(any(), any(), any());
    }
}
