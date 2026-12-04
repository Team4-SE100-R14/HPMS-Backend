package com.hpms.controller.report;

import com.hpms.dto.response.report.AuditLogDetail;
import com.hpms.dto.response.report.AuditLogItem;
import com.hpms.enums.Role;
import com.hpms.exception.AppException;
import com.hpms.exception.ReportErrorCode;
import com.hpms.service.report.AuditLogReportService;
import com.hpms.support.ControllerSliceTest;
import com.hpms.support.TestTokens;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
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

@ControllerSliceTest(AuditLogReportController.class)
class AuditLogReportControllerTest {

    private static final String LOGS = "/api/v1/reports/audit-logs";

    @Autowired private MockMvc mockMvc;
    @MockitoBean private AuditLogReportService service;

    private static AuditLogItem item() {
        return new AuditLogItem("log_1", Instant.now(), "usr_1", "doc1", "stf_1", "VIEW", "health_record", "BN-26-0001",
                "SUCCESS", false);
    }

    @Test
    @DisplayName("Administrators, doctors and nurses search; the caller's departments reach the service")
    void search() throws Exception {
        when(service.search(any(), any(), any())).thenReturn(new PageImpl<>(List.of(item()), PageRequest.of(0, 50), 1));

        for (Role role : List.of(Role.ADMIN, Role.DOCTOR, Role.NURSE)) {
            mockMvc.perform(get(LOGS).param("from", "2026-01-01").param("to", "2026-01-31")
                            .with(TestTokens.access(role, "DEP_A")))
                    .andExpect(status().isOk())
                    .andExpect(header().string("Cache-Control", "no-store"))
                    .andExpect(jsonPath("$.data[0].logId").value("log_1"))
                    .andExpect(jsonPath("$.pagination.size").value(50));
        }
        verify(service, org.mockito.Mockito.times(3)).search(
                org.mockito.ArgumentMatchers.argThat(c -> c.departmentCodes().contains("DEP_A")), any(), any());
    }

    @Test
    @DisplayName("No match answers 200 with the no-logs message; a page size over 200 is a 400")
    void emptyAndPaging() throws Exception {
        when(service.search(any(), any(), any())).thenReturn(new PageImpl<>(List.of()));

        mockMvc.perform(get(LOGS).param("from", "2026-01-01").param("to", "2026-01-31")
                        .with(TestTokens.access(Role.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("No system activity logs found matching the specified criteria."));
        mockMvc.perform(get(LOGS).param("from", "2026-01-01").param("to", "2026-01-31").param("size", "201")
                .with(TestTokens.access(Role.ADMIN))).andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("Receptionists, technicians and patients are refused; no token is a 401")
    void roles() throws Exception {
        for (Role role : List.of(Role.RECEPTIONIST, Role.PARACLINICAL_TECHNICIAN, Role.PATIENT)) {
            mockMvc.perform(get(LOGS).param("from", "2026-01-01").param("to", "2026-01-31")
                    .with(TestTokens.access(role))).andExpect(status().isForbidden());
        }
        mockMvc.perform(get(LOGS).param("from", "2026-01-01").param("to", "2026-01-31"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(service);
    }

    @Test
    @DisplayName("The service's refusals keep their status; the detail is returned")
    void detailAndRefusals() throws Exception {
        when(service.detail(any(), eq("log_1"))).thenReturn(new AuditLogDetail(item(), null));
        when(service.detail(any(), eq("log_x"))).thenThrow(new AppException(ReportErrorCode.AUDIT_LOG_NOT_FOUND));
        when(service.search(any(), any(), any())).thenThrow(new AppException(ReportErrorCode.AUDIT_SCOPE_FORBIDDEN));

        mockMvc.perform(get(LOGS + "/log_1").with(TestTokens.access(Role.NURSE, "DEP_A")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.entry.logId").value("log_1"));
        mockMvc.perform(get(LOGS + "/log_x").with(TestTokens.access(Role.DOCTOR, "DEP_A")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("RPT_010"));
        mockMvc.perform(get(LOGS).param("from", "2026-01-01").param("to", "2026-01-31")
                        .with(TestTokens.access(Role.DOCTOR)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("RPT_009"));
    }
}
