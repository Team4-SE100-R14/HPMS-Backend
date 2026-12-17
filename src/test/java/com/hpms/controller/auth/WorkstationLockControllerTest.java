package com.hpms.controller.auth;

import com.hpms.config.AuthProperties;
import com.hpms.constant.AuthConstants;
import com.hpms.dto.response.auth.AuthTokenResponse;
import com.hpms.dto.response.auth.WorkstationLockStatusResponse;
import com.hpms.enums.Role;
import com.hpms.exception.AppException;
import com.hpms.exception.AuthErrorCode;
import com.hpms.service.auth.IssuedTokens;
import com.hpms.service.auth.WorkstationLockService;
import com.hpms.service.security.workstation.WorkstationLockGuard;
import com.hpms.support.ControllerSliceTest;
import com.hpms.support.TestTokens;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockCookie;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Duration;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Controller slice tests for {@link WorkstationLockController} and {@code WorkstationLockFilter}.
 */
@ControllerSliceTest(WorkstationLockController.class)
@Import(WorkstationLockControllerTest.Properties.class)
class WorkstationLockControllerTest {

    private static final String BASE = "/api/v1/auth/workstation";

    /** Supplies cookie configuration for controller slice testing. */
    @TestConfiguration(proxyBeanMethods = false)
    static class Properties {
        @Bean
        AuthProperties authProperties() {
            return new AuthProperties("unused", "unused", true);
        }
    }

    @Autowired private MockMvc mockMvc;
    @MockitoBean private WorkstationLockService workstationLockService;
    @MockitoBean private WorkstationLockGuard workstationLockGuard;

    /** Verifies POST /lock delegates caller identity and session to service with no-store caching. */
    @Test
    @DisplayName("Lock endpoint requires authenticated access token and returns lock status")
    void shouldLockWorkstationForStaff() throws Exception {
        WorkstationLockStatusResponse statusResponse = new WorkstationLockStatusResponse(true, 0, 5, 900);
        when(workstationLockService.lock(TestTokens.USER_ID, TestTokens.SESSION_ID, "DOCTOR"))
                .thenReturn(statusResponse);

        mockMvc.perform(post(BASE + "/lock").with(TestTokens.access(Role.DOCTOR)))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.data.locked").value(true))
                .andExpect(jsonPath("$.data.maxAttempts").value(5))
                .andExpect(jsonPath("$.data.inactivityTimeoutSeconds").value(900));

        verify(workstationLockService).lock(TestTokens.USER_ID, TestTokens.SESSION_ID, "DOCTOR");
    }

    /** Verifies anonymous callers cannot trigger workstation lock. */
    @Test
    @DisplayName("Lock endpoint rejects unauthenticated requests")
    void shouldRejectAnonymousLock() throws Exception {
        mockMvc.perform(post(BASE + "/lock"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(workstationLockService);
    }

    /** Verifies locked sessions are blocked by WorkstationLockFilter on lock route with HTTP 423. */
    @Test
    @DisplayName("Filter rejects non-exempt requests with HTTP 423 when workstation is locked")
    void shouldBlockLockedSessionWith423() throws Exception {
        when(workstationLockGuard.isLocked(TestTokens.SESSION_ID)).thenReturn(true);

        mockMvc.perform(post(BASE + "/lock").with(TestTokens.access(Role.DOCTOR)))
                .andExpect(status().isLocked())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.errorCode").value("AUTH_014"));

        verifyNoInteractions(workstationLockService);
    }

    /** Verifies the filter refuses the request when the lock state cannot be read at all. */
    @Test
    @DisplayName("Filter answers 503 instead of letting the request through when the lock state is unreadable")
    void shouldRefuseRequestWhenLockStateUnavailable() throws Exception {
        when(workstationLockGuard.isLocked(TestTokens.SESSION_ID))
                .thenThrow(new AppException(AuthErrorCode.WORKSTATION_LOCK_UNAVAILABLE));

        mockMvc.perform(post(BASE + "/lock").with(TestTokens.access(Role.DOCTOR)))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.errorCode").value("AUTH_019"));

        verifyNoInteractions(workstationLockService);
    }

    /** Verifies GET /status works via refresh cookie even when workstation is locked. */
    @Test
    @DisplayName("Status endpoint allows refresh cookie lookup while workstation is locked")
    void shouldReadStatusWithCookieWhileLocked() throws Exception {
        when(workstationLockService.status(null, null, "cookie-val"))
                .thenReturn(new WorkstationLockStatusResponse(true, 2, 5, 600));

        mockMvc.perform(get(BASE + "/status")
                        .cookie(new MockCookie(AuthConstants.REFRESH_COOKIE_NAME, "cookie-val")))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.data.locked").value(true))
                .andExpect(jsonPath("$.data.failedAttempts").value(2));
    }

    /** Verifies successful unlock rotates tokens and sets the HttpOnly refresh cookie. */
    @Test
    @DisplayName("Unlock endpoint verifies password, sets rotated refresh cookie, and returns access token")
    void shouldUnlockAndRotateCookie() throws Exception {
        IssuedTokens rotated = new IssuedTokens(
                new AuthTokenResponse("fresh.jwt", "Bearer", 900, "DOCTOR", null),
                "new-refresh-cookie", Duration.ofDays(7));
        when(workstationLockService.unlock(null, null, "old-cookie", "Password@123")).thenReturn(rotated);

        mockMvc.perform(post(BASE + "/unlock")
                        .cookie(new MockCookie(AuthConstants.REFRESH_COOKIE_NAME, "old-cookie"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"Password@123\"}"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(header().string(HttpHeaders.SET_COOKIE,
                        Matchers.allOf(
                                Matchers.containsString("refresh_token=new-refresh-cookie"),
                                Matchers.containsString("HttpOnly"))))
                .andExpect(jsonPath("$.data.accessToken").value("fresh.jwt"));
    }

    /** Verifies exceeding 5 wrong unlock attempts expires the refresh cookie and returns AUTH_017. */
    @Test
    @DisplayName("Unlock clears refresh cookie and returns 401 AUTH_017 after 5 consecutive failures")
    void shouldClearCookieWhenUnlockAttemptsExceeded() throws Exception {
        when(workstationLockService.unlock(TestTokens.USER_ID, TestTokens.SESSION_ID, null, "wrong"))
                .thenThrow(new AppException(AuthErrorCode.WORKSTATION_UNLOCK_ATTEMPTS_EXCEEDED));

        mockMvc.perform(post(BASE + "/unlock")
                        .with(TestTokens.access(Role.DOCTOR))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"wrong\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.SET_COOKIE, Matchers.containsString("Max-Age=0")))
                .andExpect(jsonPath("$.errorCode").value("AUTH_017"));
    }

    /** Verifies blank password validation fails cleanly with HTTP 400. */
    @Test
    @DisplayName("Unlock rejects blank password payload with HTTP 400")
    void shouldValidateUnlockPassword() throws Exception {
        mockMvc.perform(post(BASE + "/unlock")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"\"}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(workstationLockService);
    }
}
