package com.hpms.controller.auth;

import com.hpms.dto.response.auth.CurrentAccountResponse;
import com.hpms.dto.response.auth.CurrentAccountResponse.DepartmentInfo;
import com.hpms.enums.Role;
import com.hpms.service.auth.CurrentAccountService;
import com.hpms.support.ControllerSliceTest;
import com.hpms.support.TestTokens;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ControllerSliceTest(CurrentAccountController.class)
class CurrentAccountControllerTest {

    private static final String URL = "/api/v1/auth/me";

    @Autowired private MockMvc mockMvc;
    @MockitoBean private CurrentAccountService currentAccountService;

    @Test
    @DisplayName("Should return the caller's name, role, departments and MFA state, uncached")
    void describe() throws Exception {
        when(currentAccountService.describe(TestTokens.USER_ID)).thenReturn(new CurrentAccountResponse(
                "doctor_minh", "Trần Văn Minh", "DOCTOR", List.of(new DepartmentInfo("NOI", "Khoa Nội tổng quát")),
                true));

        mockMvc.perform(get(URL).with(TestTokens.access(Role.DOCTOR, "NOI")))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.username").value("doctor_minh"))
                .andExpect(jsonPath("$.data.fullName").value("Trần Văn Minh"))
                .andExpect(jsonPath("$.data.role").value("DOCTOR"))
                .andExpect(jsonPath("$.data.departments[0].code").value("NOI"))
                .andExpect(jsonPath("$.data.departments[0].name").value("Khoa Nội tổng quát"))
                .andExpect(jsonPath("$.data.mfaEnabled").value(true));
    }

    @Test
    @DisplayName("Should be open to a patient token too")
    void patient() throws Exception {
        when(currentAccountService.describe(TestTokens.USER_ID)).thenReturn(new CurrentAccountResponse(
                "patient_lan", "Nguyễn Thị Lan", "PATIENT", List.of(), false));

        mockMvc.perform(get(URL).with(TestTokens.access(Role.PATIENT)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.departments.length()").value(0))
                .andExpect(jsonPath("$.data.mfaEnabled").value(false));
    }

    @Test
    @DisplayName("Should need a full access token: no token, a pending login or a restricted token is refused")
    void needsFullAccessToken() throws Exception {
        mockMvc.perform(get(URL)).andExpect(status().isUnauthorized());
        mockMvc.perform(get(URL).with(TestTokens.mfaPending())).andExpect(status().isForbidden());
        mockMvc.perform(get(URL).with(TestTokens.passwordChangeOnly(Role.DOCTOR))).andExpect(status().isForbidden());

        verifyNoInteractions(currentAccountService);
    }
}
