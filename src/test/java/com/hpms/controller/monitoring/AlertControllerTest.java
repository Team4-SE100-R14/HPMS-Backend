package com.hpms.controller.monitoring;

import com.hpms.dto.response.monitoring.MedicalAlertResponse;
import com.hpms.enums.Role;
import com.hpms.exception.AlertErrorCode;
import com.hpms.exception.AppException;
import com.hpms.service.monitoring.AlertStreamHub;
import com.hpms.service.monitoring.MedicalAlertService;
import com.hpms.support.ControllerSliceTest;
import com.hpms.support.TestTokens;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.Instant;
import java.util.List;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ControllerSliceTest(AlertController.class)
class AlertControllerTest {

    private static final String ALERTS = "/api/v1/monitoring/alerts";
    private static final MedicalAlertResponse ACKNOWLEDGED = new MedicalAlertResponse("alr_1", "CB-26-0001", "RED",
            "ACKNOWLEDGED", "vit_1", "inp_1", "BN-26-0001", "Tran Van B", "DEP_INPATIENT", "302/Bed-302A",
            Instant.parse("2026-11-24T03:00:00Z"), 7L, Instant.parse("2026-11-24T03:01:00Z"), "stf_1", List.of(), false);

    @Autowired private MockMvc mockMvc;
    @MockitoBean private AlertStreamHub alertStreamHub;
    @MockitoBean private MedicalAlertService alertService;

    @ParameterizedTest
    @EnumSource(value = Role.class, names = {"ADMIN", "RECEPTIONIST", "PARACLINICAL_TECHNICIAN", "PATIENT"})
    @DisplayName("Every role but nurse and doctor should be refused on all three routes before a service is reached")
    void refusesOtherRoles(Role role) throws Exception {
        mockMvc.perform(get(ALERTS + "/stream").with(TestTokens.access(role, "DEP_INPATIENT")))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(ALERTS + "/unacknowledged").with(TestTokens.access(role, "DEP_INPATIENT")))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(ALERTS + "/alr_1/acknowledge").with(TestTokens.access(role, "DEP_INPATIENT")))
                .andExpect(status().isForbidden());

        verifyNoInteractions(alertStreamHub, alertService);
    }

    @Test
    @DisplayName("Without a token every route should answer 401")
    void requiresAToken() throws Exception {
        mockMvc.perform(get(ALERTS + "/stream")).andExpect(status().isUnauthorized());
        mockMvc.perform(get(ALERTS + "/unacknowledged")).andExpect(status().isUnauthorized());
        mockMvc.perform(post(ALERTS + "/alr_1/acknowledge")).andExpect(status().isUnauthorized());
    }

    @ParameterizedTest
    @EnumSource(value = Role.class, names = {"NURSE", "DOCTOR"})
    @DisplayName("A stream should open for the wards of the token, with Last-Event-ID, without caching or proxy buffering")
    void opensStream(Role role) throws Exception {
        when(alertStreamHub.subscribe(any(), any(), anyCollection(), any(), any())).thenReturn(new SseEmitter());

        mockMvc.perform(get(ALERTS + "/stream").header("Last-Event-ID", "41")
                        .with(TestTokens.access(role, "DEP_A", "DEP_B")))
                .andExpect(request().asyncStarted())
                .andExpect(header().string("X-Accel-Buffering", "no"))
                .andExpect(header().string("Cache-Control", containsString("no-store")));

        verify(alertStreamHub).subscribe(eq(TestTokens.USER_ID), eq(TestTokens.SESSION_ID), eq(List.of("DEP_A", "DEP_B")), any(),
                eq(41L));
    }

    @Test
    @DisplayName("A Last-Event-ID that is not a number should be taken as none")
    void ignoresMalformedLastEventId() throws Exception {
        when(alertStreamHub.subscribe(any(), any(), anyCollection(), any(), any())).thenReturn(new SseEmitter());

        mockMvc.perform(get(ALERTS + "/stream").header("Last-Event-ID", "abc")
                        .with(TestTokens.access(Role.NURSE, "DEP_A")))
                .andExpect(request().asyncStarted());

        verify(alertStreamHub).subscribe(any(), any(), anyCollection(), any(), isNull());
    }

    @Test
    @DisplayName("A token with no ward should be refused a stream, not given one that stays silent")
    void streamNeedsAWard() throws Exception {
        mockMvc.perform(get(ALERTS + "/stream").with(TestTokens.access(Role.NURSE)))
                .andExpect(status().isForbidden());

        verifyNoInteractions(alertStreamHub);
    }

    @Test
    @DisplayName("The unacknowledged alerts should be read for the wards of the token and not cached")
    void unacknowledged() throws Exception {
        when(alertService.unacknowledged(List.of("DEP_A"))).thenReturn(List.of(ACKNOWLEDGED));

        mockMvc.perform(get(ALERTS + "/unacknowledged").with(TestTokens.access(Role.NURSE, "DEP_A")))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(jsonPath("$.data[0].alertCode").value("CB-26-0001"));
    }

    @Test
    @DisplayName("Taking an alert over should pass the caller and their wards, and answer the alert")
    void acknowledges() throws Exception {
        when(alertService.acknowledge("alr_1", TestTokens.USER_ID, List.of("DEP_A"))).thenReturn(ACKNOWLEDGED);

        mockMvc.perform(post(ALERTS + "/alr_1/acknowledge").with(TestTokens.access(Role.DOCTOR, "DEP_A")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACKNOWLEDGED"))
                .andExpect(jsonPath("$.data.acknowledgedByStaffId").value("stf_1"));
    }

    @Test
    @DisplayName("An alert that is unknown, or of another ward, should be 404 with its error code")
    void notFound() throws Exception {
        when(alertService.acknowledge(any(), any(), any())).thenThrow(new AppException(AlertErrorCode.ALERT_NOT_FOUND));

        mockMvc.perform(post(ALERTS + "/alr_x/acknowledge").with(TestTokens.access(Role.NURSE, "DEP_A")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("ALT_001"));
    }
}
