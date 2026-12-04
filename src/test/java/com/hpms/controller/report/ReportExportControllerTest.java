package com.hpms.controller.report;

import com.hpms.enums.Role;
import com.hpms.exception.AppException;
import com.hpms.exception.ReportErrorCode;
import com.hpms.service.report.ReportExportService;
import com.hpms.service.report.export.ExportedReport;
import com.hpms.support.ControllerSliceTest;
import com.hpms.support.TestTokens;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ControllerSliceTest(ReportExportController.class)
class ReportExportControllerTest {

    private static final String BODY = "{\"format\":\"PDF\",\"from\":\"2026-01-01\",\"to\":\"2026-01-31\"}";

    @Autowired private MockMvc mockMvc;
    @MockitoBean private ReportExportService service;

    @Test
    @DisplayName("An export is sent as a download with its seal, nothing cacheable, and the temporary file is gone")
    void download() throws Exception {
        Path file = Files.createTempFile("hpms-report-", ".pdf");
        Files.writeString(file, "%PDF-fake");
        when(service.export(any(), eq(com.hpms.enums.ReportCode.PATIENT_VOLUME), any())).thenReturn(
                new ExportedReport(file, "UC-REPORT-01A_20260102-030405.pdf", "application/pdf", "ab".repeat(32), 3));

        mockMvc.perform(post("/api/v1/reports/UC-REPORT-01A/export").contentType(MediaType.APPLICATION_JSON)
                        .content(BODY).with(TestTokens.access(Role.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(content().contentType("application/pdf"))
                .andExpect(header().string("Content-Disposition",
                        "attachment; filename=\"UC-REPORT-01A_20260102-030405.pdf\""))
                .andExpect(header().string("X-Report-SHA256", "ab".repeat(32)))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().string("%PDF-fake"));

        assertThat(file).doesNotExist();
        verify(service).export(any(), eq(com.hpms.enums.ReportCode.PATIENT_VOLUME), any());
    }

    @Test
    @DisplayName("An unknown report is 404; a missing or unknown format is 400")
    void badRequests() throws Exception {
        mockMvc.perform(post("/api/v1/reports/UC-REPORT-99/export").contentType(MediaType.APPLICATION_JSON)
                        .content(BODY).with(TestTokens.access(Role.ADMIN)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("RPT_012"));
        for (String body : List.of("{\"from\":\"2026-01-01\"}", "{\"format\":\"CSV\"}")) {
            mockMvc.perform(post("/api/v1/reports/UC-REPORT-01A/export").contentType(MediaType.APPLICATION_JSON)
                    .content(body).with(TestTokens.access(Role.ADMIN))).andExpect(status().isBadRequest());
        }
        verifyNoInteractions(service);
    }

    @Test
    @DisplayName("Nurses, receptionists and patients cannot export; no token is a 401; the service's refusal keeps its code")
    void roles() throws Exception {
        for (Role role : List.of(Role.NURSE, Role.RECEPTIONIST, Role.PATIENT, Role.PARACLINICAL_TECHNICIAN)) {
            mockMvc.perform(post("/api/v1/reports/UC-REPORT-01A/export").contentType(MediaType.APPLICATION_JSON)
                    .content(BODY).with(TestTokens.access(role))).andExpect(status().isForbidden());
        }
        mockMvc.perform(post("/api/v1/reports/UC-REPORT-01A/export").contentType(MediaType.APPLICATION_JSON)
                .content(BODY)).andExpect(status().isUnauthorized());
        verifyNoInteractions(service);

        when(service.export(any(), any(), any())).thenThrow(new AppException(ReportErrorCode.EXPORT_FORBIDDEN));
        mockMvc.perform(post("/api/v1/reports/UC-REPORT-01A/export").contentType(MediaType.APPLICATION_JSON)
                        .content(BODY).with(TestTokens.access(Role.DOCTOR)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("RPT_011"));
    }
}
