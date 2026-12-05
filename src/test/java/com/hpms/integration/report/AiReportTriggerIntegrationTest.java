package com.hpms.integration.report;

import com.hpms.dto.response.analytics.AiReportTriggerResponse;
import com.hpms.exception.AppException;
import com.hpms.integration.AbstractIntegrationTest;
import com.hpms.service.analytics.AiReportDispatcher;
import com.hpms.service.analytics.AiReportService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/** The manual branch of UC-REPORT-07 against a real PostgreSQL and Redis. */
class AiReportTriggerIntegrationTest extends AbstractIntegrationTest {

    @Autowired private AiReportService service;
    @Autowired private JdbcTemplate jdbc;

    @MockitoBean private AiReportDispatcher dispatcher;

    private ReportIntegrationFixture fixture;

    @BeforeEach
    void setUp() {
        fixture = new ReportIntegrationFixture(jdbc);
    }

    @Test
    @DisplayName("A manual run snapshots the three months, records the report and its audit entry, then cools down")
    void trigger() {
        String[] admin = fixture.staff("ADMIN");
        when(dispatcher.dispatch(any())).thenReturn(true);

        AiReportTriggerResponse response = service.trigger(admin[0], "2026-01");

        assertThat(response.reportMonth()).isEqualTo("2026-01");
        assertThat(response.factCheckStatus()).isEqualTo("PENDING");
        assertThat(response.webhookDispatched()).isTrue();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM monthly_ai_report WHERE report_id = ? AND "
                + "report_month = '2026-01' AND trigger_mode = 'MANUAL' AND triggered_by_admin_id = ?",
                Integer.class, response.reportId(), admin[1])).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM monthly_operational_metrics "
                + "WHERE report_month IN ('2026-01', '2025-12', '2025-11')", Integer.class)).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM system_audit_log WHERE action_type = "
                + "'TRIGGER_AI_REPORT' AND data_entity = 'report.ai' AND target_id = ? AND outcome = 'SUCCESS'",
                Integer.class, response.reportId())).isEqualTo(1);

        assertThatThrownBy(() -> service.trigger(admin[0], "2026-01"))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("RPT_015"));
    }
}
