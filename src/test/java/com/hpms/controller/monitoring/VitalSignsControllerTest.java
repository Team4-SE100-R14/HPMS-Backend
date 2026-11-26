package com.hpms.controller.monitoring;

import com.hpms.dto.request.monitoring.RecordVitalsRequest;
import com.hpms.dto.response.monitoring.VitalSignsResponse;
import com.hpms.enums.Role;
import com.hpms.exception.AppException;
import com.hpms.exception.VitalSignErrorCode;
import com.hpms.service.monitoring.VitalSignsService;
import com.hpms.service.monitoring.VitalSignsVoidService;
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
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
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
            new BigDecimal("37.2"), 120, 80, 16, 97, null, false, "COMPLETE", List.of(), false, null, null, null);

    @Autowired private MockMvc mockMvc;
    @MockitoBean private VitalSignsService vitalSignsService;
    @MockitoBean private VitalSignsVoidService voidService;

    @ParameterizedTest
    @EnumSource(value = Role.class, names = {"NURSE", "DOCTOR"})
    @DisplayName("Nurses and doctors should save a sheet and get 201 without caching")
    void savesSheet(Role role) throws Exception {
        when(vitalSignsService.record(any(), any(), any())).thenReturn(SAVED);

        mockMvc.perform(post(VITALS).with(TestTokens.access(role))
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.vitalsCode").value("SH-26-0001"))
                .andExpect(jsonPath("$.data.completeness").value("COMPLETE"));

        verify(vitalSignsService).record(any(RecordVitalsRequest.class), org.mockito.ArgumentMatchers.eq(TestTokens.USER_ID), any());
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

        verifyNoInteractions(vitalSignsService, voidService);
    }

    @Test
    @DisplayName("A value outside its physiological range should be reported on its field with the SRS message")
    void outOfRangeField() throws Exception {
        String body = BODY.replace("\"temperature\":37.2", "\"temperature\":45.5");

        mockMvc.perform(post(VITALS).with(TestTokens.access(Role.NURSE))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data.temperature").value("Value falls outside acceptable physiological limits."));

        verifyNoInteractions(vitalSignsService, voidService);
    }

    @Test
    @DisplayName("Missing optional values should be accepted: a partial sheet is allowed")
    void partialSheetAccepted() throws Exception {
        when(vitalSignsService.record(any(), any(), any())).thenReturn(SAVED);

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
        when(vitalSignsService.record(any(), any(), any()))
                .thenThrow(new AppException(VitalSignErrorCode.INPATIENT_NOT_UNDER_TREATMENT));

        mockMvc.perform(post(VITALS).with(TestTokens.access(Role.NURSE))
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("VIT_007"));
    }

    @Test
    @DisplayName("The form context should be read for the inpatient in the path")
    void context() throws Exception {
        when(vitalSignsService.context(org.mockito.ArgumentMatchers.eq("inp_1"), any()))
                .thenThrow(new AppException(VitalSignErrorCode.INPATIENT_NOT_FOUND));

        mockMvc.perform(get("/api/v1/monitoring/inpatients/inp_1/vitals-context").with(TestTokens.access(Role.NURSE)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("VIT_006"));
    }

    // ---- the history of a patient's sheets ----

    @Test
    @DisplayName("The history should be read for the wards of the token, voided sheets only on request, and not cached")
    void history() throws Exception {
        when(vitalSignsService.history(eq("inp_1"), eq(true), any(), eq(List.of("DEP_A"))))
                .thenReturn(new PageImpl<>(List.of(SAVED), PageRequest.of(1, 5), 11));

        mockMvc.perform(get("/api/v1/monitoring/inpatients/inp_1/vitals").param("includeVoided", "true")
                        .param("page", "1").param("size", "5")
                        .with(TestTokens.accessInWards(Role.NURSE, "DEP_A")))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")))
                .andExpect(jsonPath("$.data[0].vitalsCode").value("SH-26-0001"))
                .andExpect(jsonPath("$.pagination.totalElements").value(11))
                .andExpect(jsonPath("$.pagination.hasNext").value(true));
    }

    @Test
    @DisplayName("The history should refuse a page size beyond 100 and a negative page, and default to live sheets")
    void historyPaging() throws Exception {
        when(vitalSignsService.history(any(), eq(false), any(), any()))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 20), 0));

        mockMvc.perform(get("/api/v1/monitoring/inpatients/inp_1/vitals").param("size", "101")
                        .with(TestTokens.accessInWards(Role.NURSE, "DEP_A")))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/monitoring/inpatients/inp_1/vitals").param("page", "-1")
                        .with(TestTokens.accessInWards(Role.NURSE, "DEP_A")))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/monitoring/inpatients/inp_1/vitals")
                        .with(TestTokens.accessInWards(Role.DOCTOR, "DEP_A")))
                .andExpect(status().isOk());
    }

    // ---- voiding a sheet ----

    @Test
    @DisplayName("A nurse or doctor should void a sheet with a reason, passing their wards, and get it back voided")
    void voidsASheet() throws Exception {
        VitalSignsResponse voided = new VitalSignsResponse("vit_1", "SH-26-0001", "inp_1",
                Instant.parse("2026-11-24T02:00:00Z"), Instant.parse("2026-11-24T02:00:01Z"), "stf_1", 88,
                new BigDecimal("37.2"), 120, 80, 16, 97, null, false, "COMPLETE", List.of(), true,
                Instant.parse("2026-11-24T02:10:00Z"), "stf_2", "Wrong patient");
        when(voidService.voidSheet(eq("vit_1"), any(), eq(TestTokens.USER_ID), eq(List.of("DEP_A")))).thenReturn(voided);

        mockMvc.perform(post(VITALS + "/vit_1/void").with(TestTokens.accessInWards(Role.DOCTOR, "DEP_A"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Wrong patient\"}"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")))
                .andExpect(jsonPath("$.data.voided").value(true))
                .andExpect(jsonPath("$.data.voidReason").value("Wrong patient"))
                .andExpect(jsonPath("$.data.voidedByStaffId").value("stf_2"));
    }

    @ParameterizedTest
    @EnumSource(value = Role.class, names = {"ADMIN", "RECEPTIONIST", "PARACLINICAL_TECHNICIAN", "PATIENT"})
    @DisplayName("Other roles should be refused a void and a history before a service is reached")
    void voidAndHistoryRefuseOtherRoles(Role role) throws Exception {
        mockMvc.perform(post(VITALS + "/vit_1/void").with(TestTokens.accessInWards(role, "DEP_A"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Wrong patient\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/monitoring/inpatients/inp_1/vitals").with(TestTokens.accessInWards(role, "DEP_A")))
                .andExpect(status().isForbidden());

        verifyNoInteractions(vitalSignsService, voidService);
    }

    @Test
    @DisplayName("A void without a reason, or with a reason over 255 characters, should be refused with the field name")
    void voidNeedsAReason() throws Exception {
        mockMvc.perform(post(VITALS + "/vit_1/void").with(TestTokens.accessInWards(Role.NURSE, "DEP_A"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"   \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data.reason").exists());
        mockMvc.perform(post(VITALS + "/vit_1/void").with(TestTokens.accessInWards(Role.NURSE, "DEP_A"))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post(VITALS + "/vit_1/void").with(TestTokens.accessInWards(Role.NURSE, "DEP_A"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"" + "x".repeat(256) + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data.reason").exists());

        verifyNoInteractions(voidService);
    }

    @Test
    @DisplayName("An already voided sheet should come back as 409 with its code, and an unknown one as 404")
    void voidErrors() throws Exception {
        when(voidService.voidSheet(eq("vit_1"), any(), any(), any()))
                .thenThrow(new AppException(VitalSignErrorCode.VITAL_SIGN_ALREADY_VOIDED));
        when(voidService.voidSheet(eq("vit_x"), any(), any(), any()))
                .thenThrow(new AppException(VitalSignErrorCode.VITAL_SIGN_NOT_FOUND));

        mockMvc.perform(post(VITALS + "/vit_1/void").with(TestTokens.accessInWards(Role.NURSE, "DEP_A"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Wrong patient\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("VIT_010"));
        mockMvc.perform(post(VITALS + "/vit_x/void").with(TestTokens.accessInWards(Role.NURSE, "DEP_A"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Wrong patient\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("VIT_001"));
    }
}
