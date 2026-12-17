package com.hpms.service.analytics.impl;

import com.hpms.dto.response.analytics.AiReportTriggerResponse;
import com.hpms.dto.request.analytics.AiReportCallbackRequest;
import com.hpms.dto.response.analytics.AiReportCallbackResponse;
import com.hpms.dto.response.analytics.MonthlyMetricsReportResponse;
import com.hpms.dto.response.analytics.MonthlyMetricsResponse;
import com.hpms.dto.response.analytics.MonthlyMetricsResponse.DispositionBreakdown;
import com.hpms.entity.analytics.MonthlyAiReport;
import com.hpms.entity.auth.MedicalStaff;
import com.hpms.exception.AppException;
import com.hpms.repository.analytics.MonthlyAiReportRepository;
import com.hpms.repository.analytics.MonthlyOperationalMetricsRepository;
import com.hpms.repository.auth.MedicalStaffRepository;
import com.hpms.service.analytics.AiReportCooldownStore;
import com.hpms.service.analytics.AiReportDispatcher;
import com.hpms.service.analytics.AiReportProperties;
import com.hpms.service.analytics.MonthlyMetricsService;
import com.hpms.service.security.audit.AccountAuditRecorder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AiReportServiceImplTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-05T03:00:00Z"), ZoneOffset.UTC);
    private static final String USER = "usr_admin";

    private final MonthlyMetricsService metricsService = mock(MonthlyMetricsService.class);
    private final AiReportCooldownStore cooldownStore = mock(AiReportCooldownStore.class);
    private final AiReportDispatcher dispatcher = mock(AiReportDispatcher.class);
    private final MonthlyOperationalMetricsRepository metricsRepository = mock(MonthlyOperationalMetricsRepository.class);
    private final MonthlyAiReportRepository aiReportRepository = mock(MonthlyAiReportRepository.class);
    private final MedicalStaffRepository staffRepository = mock(MedicalStaffRepository.class);
    private final AccountAuditRecorder audit = mock(AccountAuditRecorder.class);
    private final PlatformTransactionManager transactionManager = mock(PlatformTransactionManager.class);
    private final AtomicReference<MonthlyAiReport> savedReport = new AtomicReference<>();

    private final AiReportServiceImpl service = new AiReportServiceImpl(metricsService, cooldownStore, dispatcher,
            metricsRepository, aiReportRepository, staffRepository, audit, new ObjectMapper(),
            new AiReportProperties("http://n8n.local/webhook/ai", "token", 1000, 1000, 15), CLOCK, transactionManager);

    @BeforeEach
    void setUp() {
        when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        when(cooldownStore.acquire(any(), any())).thenReturn(true);
        when(metricsService.generateForEvaluationMonth(any(), anyInt(), anyInt())).thenReturn(report());
        when(staffRepository.findStaffIdByAccountId(USER)).thenReturn(Optional.of("stf_admin"));
        when(staffRepository.getReferenceById("stf_admin")).thenReturn(mock(MedicalStaff.class));
        when(metricsRepository.findByReportMonth(any())).thenReturn(Optional.empty());
        when(aiReportRepository.save(any())).thenAnswer(invocation -> {
            MonthlyAiReport report = invocation.getArgument(0);
            savedReport.set(report);
            return report;
        });
        when(aiReportRepository.findById(any())).thenAnswer(invocation -> Optional.ofNullable(savedReport.get()));
        when(dispatcher.dispatch(any())).thenReturn(true);
    }

    @Test
    @DisplayName("A manual run is recorded, audited and dispatched, and the cooldown is taken for the month")
    void triggersAndRecords() {
        AiReportTriggerResponse response = service.trigger(USER, null);

        assertThat(response.reportMonth()).isEqualTo("2026-11");
        assertThat(response.triggerMode()).isEqualTo("MANUAL");
        assertThat(response.factCheckStatus()).isEqualTo("PENDING");
        assertThat(response.webhookDispatched()).isTrue();
        assertThat(response.cooldownUntil()).isEqualTo(Instant.parse("2026-12-05T03:15:00Z"));
        verify(cooldownStore).acquire(eq("2026-11"), eq(Duration.ofMinutes(15)));
        verify(metricsRepository).save(any());
        verify(aiReportRepository).save(any());
        verify(dispatcher).dispatch(any());
        verify(metricsService).generateForEvaluationMonth(YearMonth.of(2026, 11), 3, 5);
        verify(audit).record(eq(USER), eq("TRIGGER_AI_REPORT"), eq("report.ai"), any(), any());
    }

    @Test
    @DisplayName("An administrator may widen the window to 12 months and rank up to 15 diagnoses")
    void appliesAdminOptions() {
        service.trigger(USER, "2026-11", 12, 15);

        verify(metricsService).generateForEvaluationMonth(YearMonth.of(2026, 11), 12, 15);
    }

    @Test
    @DisplayName("Options outside 1-12 months or 1-15 diagnoses are refused before the cooldown is taken")
    void rejectsOptionsOutOfRange() {
        assertThatThrownBy(() -> service.trigger(USER, "2026-11", 13, 5))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("RPT_017"));
        assertThatThrownBy(() -> service.trigger(USER, "2026-11", 3, 16))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("RPT_017"));
        assertThatThrownBy(() -> service.trigger(USER, "2026-11", 0, 5))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("RPT_017"));
        verify(cooldownStore, never()).acquire(any(), any());
    }

    @Test
    @DisplayName("Inside the cooldown nothing is read or recorded and the SRS 429 message is returned")
    void refusesInsideCooldown() {
        when(cooldownStore.acquire(any(), any())).thenReturn(false);

        assertThatThrownBy(() -> service.trigger(USER, "2026-11"))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("RPT_015"));
        verifyNoInteractions(metricsService, metricsRepository, aiReportRepository, dispatcher);
    }

    @Test
    @DisplayName("When the n8n gateway is unavailable the run stays recorded with the fallback notice")
    void fallbackWhenGatewayUnavailable() {
        when(dispatcher.dispatch(any())).thenReturn(false);

        AiReportTriggerResponse response = service.trigger(USER, "2026-11");

        assertThat(response.factCheckStatus()).isEqualTo("AI_UNAVAILABLE");
        assertThat(response.webhookDispatched()).isFalse();
        assertThat(response.message()).isEqualTo("AI summary unavailable. Delivering standard statistical report.");
        assertThat(savedReport.get().getFactCheckStatus()).isEqualTo("AI_UNAVAILABLE");
        verify(audit).recordRefusal(eq(USER), eq("TRIGGER_AI_REPORT"), eq("report.ai"), any(), any());
    }

    @Test
    @DisplayName("A future or malformed evaluation month is refused before the cooldown is taken")
    void rejectsInvalidMonth() {
        assertThatThrownBy(() -> service.trigger(USER, "2027-01"))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("RPT_014"));
        assertThatThrownBy(() -> service.trigger(USER, "November"))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("RPT_014"));
        verify(cooldownStore, never()).acquire(any(), any());
        verify(metricsService, never()).generateForEvaluationMonth(any(), anyInt(), anyInt());
    }

    @Test
    @DisplayName("A verified callback stores the report, timestamps delivery and audits the update")
    void appliesVerifiedCallback() {
        MonthlyAiReport row = pendingRow();
        when(aiReportRepository.findById("air_1")).thenReturn(Optional.of(row));

        AiReportCallbackResponse response = service.applyResult("air_1", callback("VERIFIED", "2026-11"));

        assertThat(response.updated()).isTrue();
        assertThat(response.status()).isEqualTo("VERIFIED");
        assertThat(row.getFactCheckStatus()).isEqualTo("VERIFIED");
        assertThat(row.getAiInsightSummary()).isEqualTo("summary");
        assertThat(row.getAiInsightFull()).isEqualTo("full");
        assertThat(row.getReportS3Key()).isEqualTo("reports/year=2026/month=11/hpms_executive_report.json");
        assertThat(row.getEmailDispatchedAt()).isNotNull();
        assertThat(row.getZaloDispatchedAt()).isNotNull();
        verify(aiReportRepository).save(row);
        verify(audit).record(isNull(), eq("UPDATE"), eq("report.ai"), eq("air_1"), any());
    }

    @Test
    @DisplayName("A duplicated or late callback never overwrites a terminal status")
    void duplicateCallbackIsIgnored() {
        MonthlyAiReport row = pendingRow();
        row.setFactCheckStatus("VERIFIED");
        when(aiReportRepository.findById("air_1")).thenReturn(Optional.of(row));

        AiReportCallbackResponse response = service.applyResult("air_1", callback("FAILED", "2026-11"));

        assertThat(response.updated()).isFalse();
        assertThat(response.status()).isEqualTo("VERIFIED");
        assertThat(row.getFactCheckStatus()).isEqualTo("VERIFIED");
        verify(aiReportRepository, never()).save(any());
    }

    @Test
    @DisplayName("A callback with an unknown status or a mismatched month is a 400")
    void rejectsInvalidCallback() {
        MonthlyAiReport row = pendingRow();
        when(aiReportRepository.findById("air_1")).thenReturn(Optional.of(row));

        assertThatThrownBy(() -> service.applyResult("air_1", callback("DONE", "2026-11")))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("RPT_022"));
        assertThatThrownBy(() -> service.applyResult("air_1", callback("VERIFIED", "2026-10")))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("RPT_022"));
        verify(aiReportRepository, never()).save(any());
    }

    @Test
    @DisplayName("A callback for a run that does not exist is a 404")
    void rejectsUnknownRun() {
        when(aiReportRepository.findById("air_missing")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.applyResult("air_missing", callback("VERIFIED", "2026-11")))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("RPT_012"));
    }

    private static MonthlyAiReport pendingRow() {
        return MonthlyAiReport.builder()
                .reportId("air_1")
                .reportMonth("2026-11")
                .factCheckStatus("PENDING")
                .build();
    }

    private static AiReportCallbackRequest callback(String status, String month) {
        return new AiReportCallbackRequest("air_1", month, status, 1, 0, "summary", "full",
                "reports/year=2026/month=11/hpms_executive_report.json",
                "arn:aws:states:ap-southeast-2:123456789012:execution:hpms/monthly/1", Instant.now());
    }

    private static MonthlyMetricsReportResponse report() {
        MonthlyMetricsResponse month = new MonthlyMetricsResponse("2026-11", 12, 3, 9,
                new DispositionBreakdown(8, 3, 1, 0), 4, 2, 51.67, 4.25, 1,
                List.of(new MonthlyMetricsResponse.TopDiseaseMetric("J00", "Viêm mũi họng cấp", 5, 25.0, null)), 7, 2);
        return new MonthlyMetricsReportResponse("2026-11", "2026-09..2026-11", Instant.now(), List.of(month));
    }
}
