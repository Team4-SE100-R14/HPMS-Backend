package com.hpms.controller.monitoring;

import com.hpms.dto.request.monitoring.RecordVitalsRequest;
import com.hpms.dto.response.monitoring.VitalSignsResponse;
import com.hpms.enums.Role;
import com.hpms.exception.AppException;
import com.hpms.exception.VitalSignErrorCode;
import com.hpms.service.monitoring.VitalSignsService;
import com.hpms.support.ControllerSliceTest;
import com.hpms.support.TestTokens;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Instant;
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

@ControllerSliceTest(VitalSignsController.class)
class VitalSignsControllerTest {

    private static final String VITALS = "/api/v1/monitoring/vitals";
    private static final String BODY = "{\"inpatientId\":\"inp_1\",\"measuredAt\":\"2026-11-24T02:00:00Z\","
            + "\"pulseRate\":88,\"temperature\":37.2,\"systolicBp\":120,\"diastolicBp\":80,"
            + "\"respiratoryRate\":16,\"spo2\":97}";
    private static final VitalSignsResponse SAVED = new VitalSignsResponse("vit_1", "SH-26-0001", "inp_1",
            Instant.parse("2026-11-24T02:00:00Z"), Instant.parse("2026-11-24T02:00:01Z"), "stf_1", 88,
            new BigDecimal("37.2"), 120, 80, 16, 97, null, false, "COMPLETE", List.of());

    @Autowired private MockMvc mockMvc;
    @MockitoBean private VitalSignsService vitalSignsService;

    @ParameterizedTest
    @EnumSource(value = Role.class, names = {"NURSE", "DOCTOR"})
    @DisplayName("Nurses and doctors should save a sheet and get 201 without caching")
    void savesSheet(Role role) throws Exception {
        when(vitalSignsService.record(any(), any())).thenReturn(SAVED);

        mockMvc.perform(post(VITALS).with(TestTokens.access(role))
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.vitalsCode").value("SH-26-0001"))
                .andExpect(jsonPath("$.data.completeness").value("COMPLETE"));

        verify(vitalSignsService).record(any(RecordVitalsRequest.class), org.mockito.ArgumentMatchers.eq(TestTokens.USER_ID));
    }

    @ParameterizedTest
    @EnumSource(value = Role.class, names = {"ADMIN", "RECEPTIONIST", "PARACLINICAL_TECHNICIAN", "PATIENT"})
    @DisplayName("Every other role should be refused with 403 before the service is reached")
    void refusesOtherRoles(Role role) throws Exception {
        mockMvc.perform(post(VITALS).with(TestTokens.access(role))
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/monitoring/inpatients").with(TestTokens.access(role)))
                .andExpect(status().isForbidden());

        verifyNoInteractions(vitalSignsService);
    }

    @Test
    @DisplayName("A value outside its physiological range should be reported on its field with the SRS message")
    void outOfRangeField() throws Exception {
        String body = BODY.replace("\"temperature\":37.2", "\"temperature\":45.5");

        mockMvc.perform(post(VITALS).with(TestTokens.access(Role.NURSE))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data.temperature").value("Value falls outside acceptable physiological limits."));

        verifyNoInteractions(vitalSignsService);
    }

    @Test
    @DisplayName("Missing optional values should be accepted: a partial sheet is allowed")
    void partialSheetAccepted() throws Exception {
        when(vitalSignsService.record(any(), any())).thenReturn(SAVED);

        mockMvc.perform(post(VITALS).with(TestTokens.access(Role.NURSE)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"inpatientId\":\"inp_1\",\"measuredAt\":\"2026-11-24T02:00:00Z\",\"spo2\":93}"))
                .andExpect(status().isCreated());
    }

    @Test
    @DisplayName("The measurement time and the inpatient record are required")
    void requiredFields() throws Exception {
        mockMvc.perform(post(VITALS).with(TestTokens.access(Role.NURSE)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"spo2\":93}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data.inpatientId").exists())
                .andExpect(jsonPath("$.data.measuredAt").exists());
    }

    @Test
    @DisplayName("A discharged record should come back as 409 with its error code")
    void dischargedRefused() throws Exception {
        when(vitalSignsService.record(any(), any()))
                .thenThrow(new AppException(VitalSignErrorCode.INPATIENT_NOT_UNDER_TREATMENT));

        mockMvc.perform(post(VITALS).with(TestTokens.access(Role.NURSE))
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("VIT_007"));
    }

    @Test
    @DisplayName("The form context should be read for the inpatient in the path")
    void context() throws Exception {
        when(vitalSignsService.context("inp_1"))
                .thenThrow(new AppException(VitalSignErrorCode.INPATIENT_NOT_FOUND));

        mockMvc.perform(get("/api/v1/monitoring/inpatients/inp_1/vitals-context").with(TestTokens.access(Role.NURSE)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("VIT_006"));
    }
}
