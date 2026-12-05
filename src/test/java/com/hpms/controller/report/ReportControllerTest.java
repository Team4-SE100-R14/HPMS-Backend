package com.hpms.controller.report;

import com.hpms.dto.response.report.BedCapacityReportResponse;
import com.hpms.dto.response.report.PatientVolumeReportResponse;
import com.hpms.enums.ReportAggregation;
import com.hpms.enums.Role;
import com.hpms.exception.AppException;
import com.hpms.exception.ReportErrorCode;
import com.hpms.service.report.BedCapacityReportService;
import com.hpms.service.report.PatientVolumeReportService;
import com.hpms.support.ControllerSliceTest;
import com.hpms.support.TestTokens;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageImpl;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ControllerSliceTest(ReportController.class)
class ReportControllerTest {

    private static final String VOLUME = "/api/v1/reports/patient-volume";
    private static final String BEDS = "/api/v1/reports/bed-capacity";

    @Autowired private MockMvc mockMvc;
    @MockitoBean private PatientVolumeReportService volumeService;
    @MockitoBean private BedCapacityReportService bedService;

    @Test
    @DisplayName("An administrator gets the volume report, not cacheable")
    void volume() throws Exception {
        when(volumeService.generate(any(), any(), eq(ReportAggregation.MONTH))).thenReturn(
                new PatientVolumeReportResponse(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31),
                        ReportAggregation.MONTH, Instant.now(), false, 3, 2, 1, List.of(), List.of(), List.of(),
                        List.of()));

        mockMvc.perform(get(VOLUME).param("from", "2026-01-01").param("to", "2026-01-31").param("mode", "MONTH")
                        .with(TestTokens.access(Role.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.uniquePatients").value(3));
    }

    @Test
    @DisplayName("An empty volume report answers with the no-data message")
    void volumeEmpty() throws Exception {
        when(volumeService.generate(any(), any(), any())).thenReturn(
                new PatientVolumeReportResponse(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31),
                        ReportAggregation.YEAR, Instant.now(), true, 0, 0, 0, List.of(), List.of(), List.of(),
                        List.of()));

        mockMvc.perform(get(VOLUME).param("from", "2026-01-01").param("to", "2026-01-31").param("mode", "YEAR")
                        .with(TestTokens.access(Role.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("No patient intake records found for the selected timeframe."));
    }

    @Test
    @DisplayName("An invalid period is a 400 with the service's code")
    void invalidPeriod() throws Exception {
        when(volumeService.generate(any(), any(), any()))
                .thenThrow(new AppException(ReportErrorCode.START_AFTER_END));

        mockMvc.perform(get(VOLUME).param("from", "2026-02-01").param("to", "2026-01-01").param("mode", "MONTH")
                        .with(TestTokens.access(Role.ADMIN)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("RPT_001"));
    }

    @Test
    @DisplayName("A missing or unknown parameter is a 400")
    void badParameters() throws Exception {
        mockMvc.perform(get(VOLUME).param("from", "2026-01-01").param("to", "2026-01-31")
                        .with(TestTokens.access(Role.ADMIN)))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get(VOLUME).param("from", "2026-01-01").param("to", "2026-01-31").param("mode", "WEEK")
                        .with(TestTokens.access(Role.ADMIN)))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(volumeService);
    }

    @Test
    @DisplayName("Only an administrator may run the reports: others get 403, no token 401")
    void roles() throws Exception {
        for (Role role : List.of(Role.DOCTOR, Role.NURSE, Role.RECEPTIONIST, Role.PATIENT)) {
            mockMvc.perform(get(BEDS).with(TestTokens.access(role))).andExpect(status().isForbidden());
        }
        mockMvc.perform(get(BEDS)).andExpect(status().isUnauthorized());
        verifyNoInteractions(bedService);
    }

    @Test
    @DisplayName("The bed capacity report defaults to ALL and an unknown department is a 400")
    void bedCapacity() throws Exception {
        when(bedService.generate("ALL")).thenReturn(new BedCapacityReportResponse("ALL", Instant.now(), true, 0, null,
                null, null, 0, List.of()));
        when(bedService.generate("DEP_X")).thenThrow(new AppException(ReportErrorCode.DEPARTMENT_INVALID));

        mockMvc.perform(get(BEDS).with(TestTokens.access(Role.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("No beds configured for the selected clinical department."));
        mockMvc.perform(get(BEDS).param("department", "DEP_X").with(TestTokens.access(Role.ADMIN)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("RPT_003"));
    }

    @Test
    @DisplayName("The bed usage history is paged and a page size over the limit is a 400")
    void history() throws Exception {
        when(bedService.usageHistory(eq("ALL"), any())).thenReturn(new PageImpl<>(List.of()));

        mockMvc.perform(get(BEDS + "/history").with(TestTokens.access(Role.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pagination.size").value(50));
        mockMvc.perform(get(BEDS + "/history").param("size", "201").with(TestTokens.access(Role.ADMIN)))
                .andExpect(status().isBadRequest());
    }
}
