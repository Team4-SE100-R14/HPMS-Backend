package com.hpms.controller.report;

import com.hpms.dto.response.report.IcdFrequencyReportResponse;
import com.hpms.enums.Role;
import com.hpms.exception.AppException;
import com.hpms.exception.ReportErrorCode;
import com.hpms.service.report.IcdFrequencyReportService;
import com.hpms.service.report.MedicationSafetyReportService;
import com.hpms.service.report.VitalTrendReportService;
import com.hpms.support.ControllerSliceTest;
import com.hpms.support.TestTokens;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ControllerSliceTest(ClinicalReportController.class)
class ClinicalReportControllerTest {

    private static final String ICD = "/api/v1/reports/icd-frequency";
    private static final String VITALS = "/api/v1/reports/vital-trends";

    @Autowired private MockMvc mockMvc;
    @MockitoBean private IcdFrequencyReportService icdService;
    @MockitoBean private VitalTrendReportService vitalService;
    @MockitoBean private MedicationSafetyReportService safetyService;

    private static IcdFrequencyReportResponse report(boolean empty) {
        return new IcdFrequencyReportResponse(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31), null, null, 10,
                Instant.now(), empty, 0, 0, List.of());
    }

    @Test
    @DisplayName("Administrators and doctors get the ICD report, size 10 by default, nothing cacheable")
    void icd() throws Exception {
        when(icdService.generate(any(), any(), any(), any(), eq(10), eq(TestTokens.USER_ID))).thenReturn(report(false));

        for (Role role : List.of(Role.ADMIN, Role.DOCTOR)) {
            mockMvc.perform(get(ICD).param("from", "2026-01-01").param("to", "2026-01-31")
                            .with(TestTokens.access(role)))
                    .andExpect(status().isOk())
                    .andExpect(header().string("Cache-Control", "no-store"));
        }
    }

    @Test
    @DisplayName("An empty ICD report carries the no-data message; filters reach the service")
    void icdEmptyAndFilters() throws Exception {
        when(icdService.generate(any(), any(), any(), any(), eq(50), any())).thenReturn(report(true));

        mockMvc.perform(get(ICD).param("from", "2026-01-01").param("to", "2026-01-31").param("top", "50")
                        .param("gender", "FEMALE").param("ageGroup", "AGE_18_39").with(TestTokens.access(Role.DOCTOR)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("No valid diagnostic data found for the selected criteria."));
        verify(icdService).generate(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31), "FEMALE",
                com.hpms.enums.AgeGroup.AGE_18_39, 50, TestTokens.USER_ID);
    }

    @Test
    @DisplayName("Nurses, receptionists and patients cannot run the ICD report; a bad age band is a 400")
    void icdRoles() throws Exception {
        for (Role role : List.of(Role.NURSE, Role.RECEPTIONIST, Role.PATIENT)) {
            mockMvc.perform(get(ICD).param("from", "2026-01-01").param("to", "2026-01-31")
                    .with(TestTokens.access(role))).andExpect(status().isForbidden());
        }
        mockMvc.perform(get(ICD).param("from", "2026-01-01").param("to", "2026-01-31").param("ageGroup", "OLD")
                .with(TestTokens.access(Role.ADMIN))).andExpect(status().isBadRequest());
        verifyNoInteractions(icdService);
    }

    @Test
    @DisplayName("Only a doctor reaches the vital trends; the service's refusals keep their status and code")
    void vitals() throws Exception {
        when(vitalService.generate(eq("BN-26-0001"), any(), any(), any()))
                .thenThrow(new AppException(ReportErrorCode.PATIENT_ACCESS_DENIED));

        mockMvc.perform(get(VITALS).param("patientId", "BN-26-0001").param("resolution", "MONTH")
                        .with(TestTokens.access(Role.DOCTOR)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("RPT_008"));
        for (Role role : List.of(Role.ADMIN, Role.NURSE)) {
            mockMvc.perform(get(VITALS).param("patientId", "BN-26-0001").param("resolution", "MONTH")
                    .with(TestTokens.access(role))).andExpect(status().isForbidden());
        }
        mockMvc.perform(get(VITALS).param("patientId", "BN-26-0001")
                .with(TestTokens.access(Role.DOCTOR))).andExpect(status().isBadRequest());
        mockMvc.perform(get(VITALS).param("patientId", "BN-26-0001").param("resolution", "MONTH")
                .param("parameters", "SPO2,PULSE_RATE").with(TestTokens.access(Role.DOCTOR)));
        verify(vitalService).generate(eq("BN-26-0001"),
                eq(List.of(com.hpms.enums.VitalParameter.SPO2, com.hpms.enums.VitalParameter.PULSE_RATE)),
                eq(com.hpms.enums.VitalResolution.MONTH), eq(TestTokens.USER_ID));
    }

    @Test
    @DisplayName("Administrators and doctors get the medication safety report; severities and filters reach the service")
    void medicationSafety() throws Exception {
        when(safetyService.generate(any(), any(), any(), any(), any(), any())).thenReturn(
                new com.hpms.dto.response.report.MedicationSafetyReportResponse(LocalDate.of(2026, 1, 1),
                        LocalDate.of(2026, 1, 31), List.of(), null, null, Instant.now(), true, 0, 0, 0, 0,
                        new com.hpms.dto.response.report.MedicationSafetyReportResponse.WarningCounts(0, 0, 0), 0, 0,
                        0, 0, List.of(), List.of(), List.of(), List.of()));

        for (Role role : List.of(Role.ADMIN, Role.DOCTOR)) {
            mockMvc.perform(get("/api/v1/reports/medication-safety").param("from", "2026-01-01")
                            .param("to", "2026-01-31").param("severity", "SEVERE,MILD").param("medication", "warf")
                            .with(TestTokens.access(role)))
                    .andExpect(status().isOk())
                    .andExpect(header().string("Cache-Control", "no-store"))
                    .andExpect(jsonPath("$.message").value("No locked prescriptions found for the selected criteria."));
        }
        verify(safetyService, org.mockito.Mockito.times(2)).generate(any(), eq(LocalDate.of(2026, 1, 1)),
                eq(LocalDate.of(2026, 1, 31)),
                eq(List.of(com.hpms.enums.DdiSeverity.SEVERE, com.hpms.enums.DdiSeverity.MILD)), any(), eq("warf"));
    }

    @Test
    @DisplayName("Nurses and others cannot run the medication safety report; an unknown severity is a 400")
    void medicationSafetyRoles() throws Exception {
        for (Role role : List.of(Role.NURSE, Role.RECEPTIONIST, Role.PATIENT)) {
            mockMvc.perform(get("/api/v1/reports/medication-safety").param("from", "2026-01-01")
                    .param("to", "2026-01-31").with(TestTokens.access(role))).andExpect(status().isForbidden());
        }
        mockMvc.perform(get("/api/v1/reports/medication-safety").param("from", "2026-01-01").param("to", "2026-01-31")
                .param("severity", "HIGH").with(TestTokens.access(Role.ADMIN))).andExpect(status().isBadRequest());
        verifyNoInteractions(safetyService);
    }
}
