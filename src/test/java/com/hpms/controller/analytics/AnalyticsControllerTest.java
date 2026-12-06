package com.hpms.controller.analytics;

import com.hpms.dto.response.analytics.AiReportTriggerResponse;
import com.hpms.dto.response.analytics.MonthlyMetricsReportResponse;
import com.hpms.dto.response.analytics.MonthlyMetricsResponse;
import com.hpms.dto.response.analytics.MonthlyMetricsResponse.DispositionBreakdown;
import com.hpms.dto.response.analytics.MonthlyMetricsResponse.TopDiseaseMetric;
import com.hpms.enums.Role;
import com.hpms.exception.AppException;
import com.hpms.exception.ReportErrorCode;
import com.hpms.service.analytics.AiReportRecipientService;
import com.hpms.service.analytics.AiReportService;
import com.hpms.service.analytics.MonthlyMetricsService;
import com.hpms.support.ControllerSliceTest;
import com.hpms.support.TestTokens;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ControllerSliceTest(AnalyticsController.class)
class AnalyticsControllerTest {

    private static final String DATA = "/api/v1/analytics/monthly-data";
    private static final String TRIGGER = "/api/v1/analytics/ai-report/trigger";

    @Autowired private MockMvc mockMvc;
    @MockitoBean private MonthlyMetricsService metricsService;
    @MockitoBean private AiReportService aiReportService;
    @MockitoBean private AiReportRecipientService recipientService;

    @Test
    @DisplayName("An administrator reads the de-identified monthly metrics, not cacheable")
    void monthlyData() throws Exception {
        when(metricsService.generate(isNull())).thenReturn(report());

        mockMvc.perform(get(DATA).with(TestTokens.access(Role.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.evaluationMonth").value("2026-11"))
                .andExpect(jsonPath("$.data.months[0].totalOutpatientVisits").value(12))
                .andExpect(jsonPath("$.data.months[0].dispositions.transferredToAnotherHospital").value(1));
    }

    @Test
    @DisplayName("The n8n workflow may ask for the months it wants; a bad month is a 400")
    void requestedMonths() throws Exception {
        when(metricsService.generate(List.of("2026-11", "2026-10", "2026-09"))).thenReturn(report());
        when(metricsService.generate(List.of("2026-13"))).thenThrow(new AppException(ReportErrorCode.INVALID_REPORT_MONTH));

        mockMvc.perform(get(DATA).param("months", "2026-11,2026-10,2026-09").with(TestTokens.access(Role.ADMIN)))
                .andExpect(status().isOk());
        mockMvc.perform(get(DATA).param("months", "2026-13").with(TestTokens.access(Role.ADMIN)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("RPT_014"));
    }

    @Test
    @DisplayName("A manual trigger is accepted with 202 and answers the fallback notice when AI is unavailable")
    void trigger() throws Exception {
        when(aiReportService.trigger(TestTokens.USER_ID, null)).thenReturn(new AiReportTriggerResponse("air_1",
                "2026-11", "2026-09..2026-11", Instant.now(), "MANUAL", "AI_UNAVAILABLE", false,
                Instant.now().plusSeconds(900), "AI summary unavailable. Delivering standard statistical report.",
                "DISCLAIMER"));

        mockMvc.perform(post(TRIGGER).with(TestTokens.access(Role.ADMIN)))
                .andExpect(status().isAccepted())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.reportId").value("air_1"))
                .andExpect(jsonPath("$.message").value(
                        "AI summary unavailable. Delivering standard statistical report."));
    }

    @Test
    @DisplayName("A second trigger inside the cooldown is a 429 with the SRS message")
    void cooldown() throws Exception {
        when(aiReportService.trigger(any(), eq("2026-11")))
                .thenThrow(new AppException(ReportErrorCode.AI_REPORT_COOLDOWN));

        mockMvc.perform(post(TRIGGER).param("month", "2026-11").with(TestTokens.access(Role.ADMIN)))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.errorCode").value("RPT_015"))
                .andExpect(jsonPath("$.message").value(
                        "Monthly AI reporting workflow was triggered recently. Please wait before re-triggering."));
    }

    @Test
    @DisplayName("Only an administrator may use the analytics endpoints")
    void roles() throws Exception {
        for (Role role : List.of(Role.DOCTOR, Role.NURSE, Role.RECEPTIONIST, Role.PATIENT)) {
            mockMvc.perform(get(DATA).with(TestTokens.access(role))).andExpect(status().isForbidden());
            mockMvc.perform(post(TRIGGER).with(TestTokens.access(role))).andExpect(status().isForbidden());
        }
        mockMvc.perform(get(DATA)).andExpect(status().isUnauthorized());
        mockMvc.perform(post(TRIGGER)).andExpect(status().isUnauthorized());
        verifyNoInteractions(metricsService, aiReportService);
    }

    @Test
    @DisplayName("The administrator may choose up to 12 months and 15 diagnoses")
    void acceptsAdminOptions() throws Exception {
        when(metricsService.generate(isNull(), eq(15))).thenReturn(report());
        when(aiReportService.trigger(TestTokens.USER_ID, "2026-11", 12, 15))
                .thenReturn(new AiReportTriggerResponse("air_2", "2026-11", "2026-01..2026-11", Instant.now(),
                        "MANUAL", "PENDING", true, Instant.now().plusSeconds(900),
                        "AI report workflow triggered.", "DISCLAIMER"));

        mockMvc.perform(get(DATA).param("topDiseases", "15").with(TestTokens.access(Role.ADMIN)))
                .andExpect(status().isOk());
        mockMvc.perform(post(TRIGGER).param("month", "2026-11")
                        .param("monthsCount", "12").param("topDiseases", "15")
                        .with(TestTokens.access(Role.ADMIN)))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.reportId").value("air_2"));
    }

    @Test
    @DisplayName("An option outside the allowed range is a 400 from the service")
    void rejectsOptionsOutOfRange() throws Exception {
        when(aiReportService.trigger(any(), eq("2026-11"), eq(13), eq(5)))
                .thenThrow(new AppException(ReportErrorCode.AI_REPORT_CONFIG_INVALID));

        mockMvc.perform(post(TRIGGER).param("month", "2026-11")
                        .param("monthsCount", "13").param("topDiseases", "5")
                        .with(TestTokens.access(Role.ADMIN)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("RPT_017"));
    }

    private static MonthlyMetricsReportResponse report() {
        MonthlyMetricsResponse month = new MonthlyMetricsResponse("2026-11", 12, 3, 9,
                new DispositionBreakdown(8, 3, 1, 0), 4, 2, 82.5, 4.25, 1,
                List.of(new TopDiseaseMetric("J00", "Viêm mũi họng cấp", 5, 25.0, null)), 7, 2);
        return new MonthlyMetricsReportResponse("2026-11", "2026-09..2026-11", Instant.now(), List.of(month));
    }
}
