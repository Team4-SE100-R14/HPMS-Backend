package com.hpms.controller.monitoring;

import com.hpms.dto.response.monitoring.MonitoringThresholdConfigResponse;
import com.hpms.dto.response.monitoring.MonitoringThresholdConfigResponse.ParameterThreshold;
import com.hpms.enums.Role;
import com.hpms.service.monitoring.MonitoringThresholdAdminService;
import com.hpms.support.ControllerSliceTest;
import com.hpms.support.TestTokens;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ControllerSliceTest(AdminMonitoringThresholdController.class)
class AdminMonitoringThresholdControllerTest {

    private static final String URL = "/api/v1/admin/monitoring-thresholds";

    @Autowired private MockMvc mockMvc;
    @MockitoBean private MonitoringThresholdAdminService service;

    private static MonitoringThresholdConfigResponse sampleResponse() {
        return new MonitoringThresholdConfigResponse(
                List.of(new ParameterThreshold("SPO2", "%", new BigDecimal("50"), new BigDecimal("100"),
                        false, new BigDecimal("91"), new BigDecimal("93"), null, null,
                        Instant.parse("2026-12-27T14:30:00Z"))),
                2, 15);
    }

    @Test
    @DisplayName("ADMIN can fetch and update SPTT monitoring thresholds")
    void adminGetsAndUpdatesThresholds() throws Exception {
        when(service.getConfig()).thenReturn(sampleResponse());
        when(service.updateConfig(any(), eq(TestTokens.USER_ID))).thenReturn(sampleResponse());

        mockMvc.perform(get(URL).with(TestTokens.access(Role.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.yellowParameterCount").value(2))
                .andExpect(jsonPath("$.data.alertSuppressionMinutes").value(15))
                .andExpect(jsonPath("$.data.parameters[0].parameterName").value("SPO2"));

        String validBody = """
                {
                  "parameters": [
                    {"parameterName": "SPO2", "redLowMax": 91, "yellowLowMax": 93, "yellowHighMin": null, "redHighMin": null}
                  ],
                  "yellowParameterCount": 2,
                  "alertSuppressionMinutes": 15
                }
                """;
        mockMvc.perform(put(URL).with(TestTokens.access(Role.ADMIN))
                        .contentType(MediaType.APPLICATION_JSON).content(validBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.parameters[0].redLowMax").value(91));

        verify(service).updateConfig(any(), eq(TestTokens.USER_ID));
    }

    @Test
    @DisplayName("Invalid payloads return 400 and never reach the service")
    void validatesRequestBody() throws Exception {
        String invalidBody = """
                {
                  "parameters": [],
                  "yellowParameterCount": 0,
                  "alertSuppressionMinutes": 0
                }
                """;
        mockMvc.perform(put(URL).with(TestTokens.access(Role.ADMIN))
                        .contentType(MediaType.APPLICATION_JSON).content(invalidBody))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("SYS_002"));

        verifyNoInteractions(service);
    }

    @Test
    @DisplayName("Only ADMIN may access monitoring threshold endpoints")
    void adminOnlyAccess() throws Exception {
        for (Role role : new Role[] {Role.DOCTOR, Role.NURSE, Role.RECEPTIONIST, Role.PARACLINICAL_TECHNICIAN,
                Role.PATIENT}) {
            mockMvc.perform(get(URL).with(TestTokens.access(role))).andExpect(status().isForbidden());
            mockMvc.perform(put(URL).with(TestTokens.access(role))
                            .contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isForbidden());
        }
        mockMvc.perform(get(URL)).andExpect(status().isUnauthorized());
        verifyNoInteractions(service);
    }
}
