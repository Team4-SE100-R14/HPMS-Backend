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
    @DisplayName("An administrator searches")
    void search() throws Exception {
        when(service.search(any(), any())).thenReturn(new PageImpl<>(List.of(item()), PageRequest.of(0, 50), 1));

        mockMvc.perform(get(LOGS).param("from", "2026-01-01").param("to", "2026-01-31")
                        .with(TestTokens.access(Role.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data[0].logId").value("log_1"))
                .andExpect(jsonPath("$.pagination.size").value(50));
        verify(service).search(any(), any());
    }

    @Test
    @DisplayName("No match answers 200 with the no-logs message; a page size over 200 is a 400")
    void emptyAndPaging() throws Exception {
        when(service.search(any(), any())).thenReturn(new PageImpl<>(List.of()));

        mockMvc.perform(get(LOGS).param("from", "2026-01-01").param("to", "2026-01-31")
                        .with(TestTokens.access(Role.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("No system activity logs found matching the specified criteria."));
        mockMvc.perform(get(LOGS).param("from", "2026-01-01").param("to", "2026-01-31").param("size", "201")
                .with(TestTokens.access(Role.ADMIN))).andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("Every role but the administrator is refused, on the list and the detail; no token is a 401")
    void roles() throws Exception {
        for (Role role : List.of(Role.DOCTOR, Role.NURSE, Role.RECEPTIONIST, Role.PARACLINICAL_TECHNICIAN,
                Role.PATIENT)) {
            mockMvc.perform(get(LOGS).param("from", "2026-01-01").param("to", "2026-01-31")
                    .with(TestTokens.access(role, "DEP_A"))).andExpect(status().isForbidden());
            mockMvc.perform(get(LOGS + "/log_1").with(TestTokens.access(role, "DEP_A")))
                    .andExpect(status().isForbidden());
        }
        mockMvc.perform(get(LOGS).param("from", "2026-01-01").param("to", "2026-01-31"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(service);
    }

    @Test
    @DisplayName("The detail is returned; an unknown entry is a 404")
    void detailAndRefusals() throws Exception {
        when(service.detail(eq("log_1"))).thenReturn(new AuditLogDetail(item(), null));
        when(service.detail(eq("log_x"))).thenThrow(new AppException(ReportErrorCode.AUDIT_LOG_NOT_FOUND));

        mockMvc.perform(get(LOGS + "/log_1").with(TestTokens.access(Role.ADMIN)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.entry.logId").value("log_1"));
        mockMvc.perform(get(LOGS + "/log_x").with(TestTokens.access(Role.ADMIN)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("RPT_010"));
    }
}
