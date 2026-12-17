package com.hpms.controller.analytics;

import com.hpms.dto.response.analytics.AiReportDetailResponse;
import com.hpms.dto.response.analytics.AiReportDownloadResponse;
import com.hpms.enums.Role;
import com.hpms.exception.AppException;
import com.hpms.exception.ReportErrorCode;
import com.hpms.service.analytics.AiReportQueryService;
import com.hpms.support.ControllerSliceTest;
import com.hpms.support.TestTokens;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ControllerSliceTest(AiReportQueryController.class)
class AiReportQueryControllerTest {

    private static final String BASE = "/api/v1/analytics/ai-report";

    @Autowired private MockMvc mockMvc;
    @MockitoBean private AiReportQueryService queryService;

    @Test
    @DisplayName("An administrator reads the latest run of a month, not cacheable")
    void latest() throws Exception {
        when(queryService.findByMonth("2026-11")).thenReturn(detail());

        mockMvc.perform(get(BASE).param("month", "2026-11").with(TestTokens.access(Role.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.reportId").value("air_1"))
                .andExpect(jsonPath("$.data.factCheckStatus").value("VERIFIED"));
    }

    @Test
    @DisplayName("The download endpoint answers a presigned URL")
    void download() throws Exception {
        when(queryService.download("air_1"))
                .thenReturn(new AiReportDownloadResponse("https://gold/x?sig=1", 900));

        mockMvc.perform(get(BASE + "/air_1/download").with(TestTokens.access(Role.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.url").value("https://gold/x?sig=1"))
                .andExpect(jsonPath("$.data.expiresInSeconds").value(900));
    }

    @Test
    @DisplayName("A run whose report is not downloadable is a 409")
    void downloadUnavailable() throws Exception {
        when(queryService.download(eq("air_1")))
                .thenThrow(new AppException(ReportErrorCode.AI_REPORT_DOWNLOAD_UNAVAILABLE));

        mockMvc.perform(get(BASE + "/air_1/download").with(TestTokens.access(Role.ADMIN)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("RPT_023"));
    }

    @Test
    @DisplayName("Only an administrator may read reports")
    void roles() throws Exception {
        for (Role role : List.of(Role.DOCTOR, Role.NURSE, Role.RECEPTIONIST, Role.PATIENT)) {
            mockMvc.perform(get(BASE).param("month", "2026-11").with(TestTokens.access(role)))
                    .andExpect(status().isForbidden());
            mockMvc.perform(get(BASE + "/air_1").with(TestTokens.access(role)))
                    .andExpect(status().isForbidden());
        }
        mockMvc.perform(get(BASE).param("month", "2026-11")).andExpect(status().isUnauthorized());
        verifyNoInteractions(queryService);
    }

    private static AiReportDetailResponse detail() {
        return new AiReportDetailResponse("air_1", "2026-11", "2026-09..2026-11", "VERIFIED",
                "summary", "{}", "reports/x.json", "arn:aws:states:ap-southeast-2:1:execution:hpms/1",
                Instant.parse("2026-12-08T01:00:00Z"), Instant.parse("2026-12-08T01:00:05Z"),
                Instant.parse("2026-12-08T01:00:05Z"), true);
    }
}
