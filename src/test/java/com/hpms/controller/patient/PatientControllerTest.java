package com.hpms.controller.patient;

import com.hpms.dto.response.patient.UnmaskResponse;
import com.hpms.enums.PiiField;
import com.hpms.enums.Role;
import com.hpms.exception.AppException;
import com.hpms.exception.PatientErrorCode;
import com.hpms.service.patient.PatientPiiService;
import com.hpms.support.ControllerSliceTest;
import com.hpms.support.TestTokens;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ControllerSliceTest(PatientController.class)
class PatientControllerTest {

    private static final String URL = "/api/v1/patients/BN-26-0001/unmask";

    @Autowired private MockMvc mockMvc;
    @MockitoBean private PatientPiiService patientPiiService;

    @Test
    @DisplayName("Unmask should return the value without caching and hand the caller and the role to the service")
    void unmask() throws Exception {
        when(patientPiiService.unmask(any(), any(), any(), any()))
                .thenReturn(UnmaskResponse.of(PiiField.CITIZEN_ID, "079090000123"));

        mockMvc.perform(post(URL).with(TestTokens.access(Role.RECEPTIONIST))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"attribute\":\"CITIZEN_ID\"}"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Pragma", "no-cache"))
                .andExpect(jsonPath("$.data.attribute").value("CITIZEN_ID"))
                .andExpect(jsonPath("$.data.value").value("079090000123"))
                .andExpect(jsonPath("$.data.displaySeconds").value(30));

        verify(patientPiiService).unmask(TestTokens.USER_ID, "RECEPTIONIST", "BN-26-0001", PiiField.CITIZEN_ID);
    }

    @Test
    @DisplayName("The role check belongs to the service, so a doctor's request reaches it with the doctor role")
    void roleIsDecidedByTheService() throws Exception {
        when(patientPiiService.unmask(any(), any(), any(), any()))
                .thenThrow(new AppException(PatientErrorCode.PII_UNMASK_FORBIDDEN));

        mockMvc.perform(post(URL).with(TestTokens.access(Role.NURSE))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"attribute\":\"PHONE_NUMBER\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("PAT_006"));

        verify(patientPiiService).unmask(TestTokens.USER_ID, "NURSE", "BN-26-0001", PiiField.PHONE_NUMBER);
    }

    @Test
    @DisplayName("A missing or unknown attribute should be a 400 and never reach the service")
    void validation() throws Exception {
        mockMvc.perform(post(URL).with(TestTokens.access(Role.RECEPTIONIST))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorCode").value("SYS_002"));
        mockMvc.perform(post(URL).with(TestTokens.access(Role.RECEPTIONIST))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"attribute\":\"PASSWORD\"}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(patientPiiService);
    }

    @Test
    @DisplayName("Without a full access token the route is closed")
    void unauthenticated() throws Exception {
        String body = "{\"attribute\":\"CITIZEN_ID\"}";
        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post(URL).with(TestTokens.mfaPending())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(URL).with(TestTokens.passwordChangeOnly(Role.RECEPTIONIST))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());

        verifyNoInteractions(patientPiiService);
    }
}
