package com.hpms.controller.auth;

import com.hpms.dto.response.auth.RecoveryCodeStatusResponse;
import com.hpms.dto.response.auth.RecoveryCodesResponse;
import com.hpms.enums.Role;
import com.hpms.service.auth.MfaRecoveryCodeService;
import com.hpms.support.ControllerSliceTest;
import com.hpms.support.TestTokens;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ControllerSliceTest(MfaRecoveryCodeController.class)
class MfaRecoveryCodeControllerTest {

    private static final String URL = "/api/v1/auth/mfa/recovery-codes/regenerate";
    private static final String STATUS_URL = "/api/v1/auth/mfa/recovery-codes/status";

    @Autowired private MockMvc mockMvc;
    @MockitoBean private MfaRecoveryCodeService recoveryCodeService;

    @Test
    @DisplayName("Regenerate with a password and an authenticator code should return the new codes uncached")
    void regenerateWithTotp() throws Exception {
        when(recoveryCodeService.regenerate(any(), any(), any(), any()))
                .thenReturn(new RecoveryCodesResponse(List.of("ABCDE23456", "FGHJK78923")));

        mockMvc.perform(post(URL).with(TestTokens.access(Role.DOCTOR)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"Pass#word123\",\"code\":\"123456\"}"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.recoveryCodes.length()").value(2))
                .andExpect(jsonPath("$.data.recoveryCodes[0]").value("ABCDE23456"));

        verify(recoveryCodeService).regenerate(TestTokens.USER_ID, "Pass#word123", "123456", null);
    }

    @Test
    @DisplayName("Regenerate with a recovery code instead should pass that code on")
    void regenerateWithRecoveryCode() throws Exception {
        when(recoveryCodeService.regenerate(any(), any(), any(), any()))
                .thenReturn(new RecoveryCodesResponse(List.of("ABCDE23456")));

        mockMvc.perform(post(URL).with(TestTokens.access(Role.NURSE)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"Pass#word123\",\"recoveryCode\":\"ABCDE23456\"}"))
                .andExpect(status().isOk());

        verify(recoveryCodeService).regenerate(TestTokens.USER_ID, "Pass#word123", null, "ABCDE23456");
    }

    @Test
    @DisplayName("Exactly one second factor of the right shape is required")
    void validation() throws Exception {
        String[] bodies = {
                "{}",
                "{\"code\":\"123456\"}",
                "{\"currentPassword\":\"Pass#word123\"}",
                "{\"currentPassword\":\"Pass#word123\",\"code\":\"123456\",\"recoveryCode\":\"ABCDE23456\"}",
                "{\"currentPassword\":\"Pass#word123\",\"code\":\"12345\"}",
                "{\"currentPassword\":\"Pass#word123\",\"recoveryCode\":\"short\"}"
        };
        for (String body : bodies) {
            mockMvc.perform(post(URL).with(TestTokens.access(Role.DOCTOR))
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
        }
        verifyNoInteractions(recoveryCodeService);
    }

    @Test
    @DisplayName("It needs a full access token: the pending-login and restricted tokens are refused")
    void needsFullAccessToken() throws Exception {
        String body = "{\"currentPassword\":\"Pass#word123\",\"code\":\"123456\"}";

        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post(URL).with(TestTokens.mfaPending()).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(URL).with(TestTokens.passwordChangeOnly(Role.DOCTOR))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());

        verifyNoInteractions(recoveryCodeService);
    }

    @Test
    @DisplayName("Status should return the unused count of the caller, uncached")
    void readStatus() throws Exception {
        when(recoveryCodeService.status(TestTokens.USER_ID)).thenReturn(new RecoveryCodeStatusResponse(6, 8, true));

        mockMvc.perform(get(STATUS_URL).with(TestTokens.access(Role.PATIENT)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.remainingCount").value(6))
                .andExpect(jsonPath("$.data.totalCount").value(8))
                .andExpect(jsonPath("$.data.mfaEnabled").value(true));
    }

    @Test
    @DisplayName("Status needs a full access token as well")
    void statusNeedsFullAccessToken() throws Exception {
        mockMvc.perform(get(STATUS_URL)).andExpect(status().isUnauthorized());
        mockMvc.perform(get(STATUS_URL).with(TestTokens.mfaPending())).andExpect(status().isForbidden());
        mockMvc.perform(get(STATUS_URL).with(TestTokens.passwordChangeOnly(Role.NURSE)))
                .andExpect(status().isForbidden());

        verifyNoInteractions(recoveryCodeService);
    }
}
