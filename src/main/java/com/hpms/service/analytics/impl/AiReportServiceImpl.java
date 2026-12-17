package com.hpms.service.analytics.impl;

import com.hpms.constant.AccountConstants;
import com.hpms.constant.AuditConstants;
import com.hpms.constant.ReportConstants;
import com.hpms.dto.request.analytics.AiReportCallbackRequest;
import com.hpms.dto.response.analytics.AiReportCallbackResponse;
import com.hpms.dto.response.analytics.AiReportTriggerResponse;
import com.hpms.dto.response.analytics.MonthlyMetricsReportResponse;
import com.hpms.dto.response.analytics.MonthlyMetricsResponse;
import com.hpms.entity.analytics.MonthlyAiReport;
import com.hpms.entity.analytics.MonthlyOperationalMetrics;
import com.hpms.exception.AppException;
import com.hpms.exception.ReportErrorCode;
import com.hpms.repository.analytics.MonthlyAiReportRepository;
import com.hpms.repository.analytics.MonthlyOperationalMetricsRepository;
import com.hpms.repository.auth.MedicalStaffRepository;
import com.hpms.service.analytics.AiReportCooldownStore;
import com.hpms.service.analytics.AiReportDispatch;
import com.hpms.service.analytics.AiReportDispatcher;
import com.hpms.service.analytics.AiReportLimits;
import com.hpms.service.analytics.AiReportProperties;
import com.hpms.service.analytics.AiReportRecipientService;
import com.hpms.service.analytics.AiReportService;
import com.hpms.service.analytics.MonthlyMetricsService;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.util.AuditJson;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.UUID;

/**
 * The manual branch of UC-REPORT-07. The scheduled branch belongs to the n8n daemon, which calls the same data
 * endpoint; both branches use the same compiled payload and the same audit action.
 *
 * <p>Order of a run: validate the month, take the 15-minute cooldown, compile and snapshot the metrics, record the
 * run and its audit entry, then start the workflow. The webhook is called after the database transaction, so a slow
 * gateway never holds a connection and a recorded run is never rolled back by an unreachable AI service.
 */
@Service
public class AiReportServiceImpl implements AiReportService {

    private static final int DEFAULT_COOLDOWN_MINUTES = ReportConstants.AI_REPORT_COOLDOWN_MINUTES;

    private final MonthlyMetricsService monthlyMetricsService;
    private final AiReportCooldownStore cooldownStore;
    private final AiReportDispatcher reportDispatcher;
    private final MonthlyOperationalMetricsRepository operationalMetricsRepository;
    private final MonthlyAiReportRepository aiReportRepository;
    private final MedicalStaffRepository staffRepository;
    private final AccountAuditRecorder auditRecorder;
    private final ObjectMapper objectMapper;
    private final AiReportProperties reportProperties;
    private final Clock clock;
    private final TransactionTemplate transactionTemplate;
    private final AiReportRecipientService recipientService;

    @Autowired
    public AiReportServiceImpl(MonthlyMetricsService monthlyMetricsService, AiReportCooldownStore cooldownStore,
                               AiReportDispatcher reportDispatcher,
                               MonthlyOperationalMetricsRepository operationalMetricsRepository,
                               MonthlyAiReportRepository aiReportRepository, MedicalStaffRepository staffRepository,
                               AccountAuditRecorder auditRecorder, ObjectMapper objectMapper,
                               AiReportProperties reportProperties, Clock clock,
                               PlatformTransactionManager transactionManager,
                               AiReportRecipientService recipientService) {
        this.monthlyMetricsService = monthlyMetricsService;
        this.cooldownStore = cooldownStore;
        this.reportDispatcher = reportDispatcher;
        this.operationalMetricsRepository = operationalMetricsRepository;
        this.aiReportRepository = aiReportRepository;
        this.staffRepository = staffRepository;
        this.auditRecorder = auditRecorder;
        this.objectMapper = objectMapper;
        this.reportProperties = reportProperties;
        this.clock = clock;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.recipientService = recipientService;
    }

    /** Backwards-compatible constructor for unit tests that do not configure recipients. */
    public AiReportServiceImpl(MonthlyMetricsService monthlyMetricsService, AiReportCooldownStore cooldownStore,
                               AiReportDispatcher reportDispatcher,
                               MonthlyOperationalMetricsRepository operationalMetricsRepository,
                               MonthlyAiReportRepository aiReportRepository, MedicalStaffRepository staffRepository,
                               AccountAuditRecorder auditRecorder, ObjectMapper objectMapper,
                               AiReportProperties reportProperties, Clock clock,
                               PlatformTransactionManager transactionManager) {
        this(monthlyMetricsService, cooldownStore, reportDispatcher, operationalMetricsRepository,
                aiReportRepository, staffRepository, auditRecorder, objectMapper, reportProperties,
                clock, transactionManager, null);
    }

    @Override
    public AiReportTriggerResponse trigger(String actorUserId, String month) {
        return trigger(actorUserId, month, null, null, null, null);
    }

    @Override
    public AiReportTriggerResponse trigger(String actorUserId, String month, Integer monthsCount, Integer topDiseases) {
        return trigger(actorUserId, month, monthsCount, topDiseases, null, null);
    }

    @Override
    public AiReportTriggerResponse trigger(String actorUserId, String month, Integer monthsCount, Integer topDiseases,
                                           String compareMonth, Integer compareMonthsCount) {
        int monthsToCompare = AiReportLimits.validateMonthsCount(monthsCount);
        int topDiseasesLimit = AiReportLimits.validateTopDiseasesLimit(topDiseases);
        YearMonth evaluationMonth = resolveEvaluationMonth(month);
        String validatedCompareMonth = null;
        Integer validatedCompareMonthsCount = null;
        if (compareMonth != null && !compareMonth.isBlank()) {
            validatedCompareMonth = resolveEvaluationMonth(compareMonth).toString();
            validatedCompareMonthsCount = compareMonthsCount == null
                    ? monthsToCompare
                    : AiReportLimits.validateMonthsCount(compareMonthsCount);
        }
        Duration cooldownDuration = Duration.ofMinutes(resolveCooldownMinutes());
        if (!cooldownStore.acquire(evaluationMonth.toString(), cooldownDuration)) {
            throw new AppException(ReportErrorCode.AI_REPORT_COOLDOWN);
        }

        MonthlyMetricsReportResponse compiledMetrics =
                monthlyMetricsService.generateForEvaluationMonth(evaluationMonth, monthsToCompare, topDiseasesLimit);
        Instant triggeredAt = clock.instant();
        String reportId = "air_" + UUID.randomUUID();
        String staffId = staffRepository.findStaffIdByAccountId(actorUserId).orElse(null);
        saveReportRunAndAudit(reportId, evaluationMonth, compiledMetrics, triggeredAt, actorUserId, staffId,
                monthsToCompare, topDiseasesLimit);

        List<String> activeRecipientEmails = recipientService == null ? List.of() : recipientService.activeEmails();
        List<String> activeTelegramChatIds = recipientService == null
                ? List.of()
                : recipientService.activeTelegramChatIds();
        boolean workflowAccepted = reportDispatcher.dispatch(new AiReportDispatch(
                reportId,
                evaluationMonth.toString(),
                compiledMetrics.comparisonPeriod(),
                triggeredAt,
                ReportConstants.AI_TRIGGER_MANUAL,
                compiledMetrics,
                monthsToCompare,
                validatedCompareMonth,
                validatedCompareMonthsCount,
                activeRecipientEmails,
                activeTelegramChatIds));
        if (!workflowAccepted) {
            markReportUnavailable(reportId, evaluationMonth, actorUserId);
        }
        return new AiReportTriggerResponse(
                reportId,
                evaluationMonth.toString(),
                compiledMetrics.comparisonPeriod(),
                triggeredAt,
                ReportConstants.AI_TRIGGER_MANUAL,
                workflowAccepted ? ReportConstants.AI_STATUS_PENDING : ReportConstants.AI_STATUS_UNAVAILABLE,
                workflowAccepted,
                triggeredAt.plus(cooldownDuration),
                workflowAccepted ? ReportConstants.MSG_AI_TRIGGER_ACCEPTED : ReportConstants.MSG_AI_SUMMARY_UNAVAILABLE,
                ReportConstants.AI_REPORT_DISCLAIMER);
    }

    /** Snapshots the chosen months, records the run and writes its audit entry in one transaction. */
    private void saveReportRunAndAudit(String reportId, YearMonth evaluationMonth,
                                       MonthlyMetricsReportResponse compiledMetrics, Instant triggeredAt,
                                       String actorUserId, String staffId, int monthsCount, int topDiseasesLimit) {
        transactionTemplate.executeWithoutResult(status -> {
            for (MonthlyMetricsResponse monthMetrics : compiledMetrics.months()) {
                upsertMonthlyOperationalMetrics(monthMetrics, triggeredAt);
            }
            aiReportRepository.save(MonthlyAiReport.builder()
                    .reportId(reportId)
                    .reportMonth(evaluationMonth.toString())
                    .comparisonPeriod(compiledMetrics.comparisonPeriod())
                    .inputMetricsSnapshot(objectMapper.writeValueAsString(compiledMetrics))
                    .factCheckStatus(ReportConstants.AI_STATUS_PENDING)
                    .triggerMode(ReportConstants.AI_TRIGGER_MANUAL)
                    .triggeredByAdmin(staffId == null ? null : staffRepository.getReferenceById(staffId))
                    .generatedAt(triggeredAt)
                    .build());
            auditRecorder.record(actorUserId, AuditConstants.ACTION_TRIGGER_AI_REPORT, AuditConstants.ENTITY_AI_REPORT,
                    reportId, AuditJson.object().put("reportMonth", evaluationMonth.toString())
                            .put("comparisonPeriod", compiledMetrics.comparisonPeriod())
                            .put("triggerMode", ReportConstants.AI_TRIGGER_MANUAL)
                            .put("monthsCount", monthsCount)
                            .put("topDiseases", topDiseasesLimit).build());
        });
    }

    private void upsertMonthlyOperationalMetrics(MonthlyMetricsResponse monthMetrics, Instant snapshotTime) {
        MonthlyOperationalMetrics entity = operationalMetricsRepository.findByReportMonth(monthMetrics.reportMonth())
                .orElseGet(() -> MonthlyOperationalMetrics.builder()
                        .metricId("mom_" + UUID.randomUUID())
                        .reportMonth(monthMetrics.reportMonth())
                        .createdAt(snapshotTime)
                        .build());
        YearMonth reportMonth = YearMonth.parse(monthMetrics.reportMonth());
        boolean isMonthClosed = reportMonth.isBefore(YearMonth.from(snapshotTime.atZone(AccountConstants.HOSPITAL_ZONE)));
        entity.setTotalOutpatientVisits(Math.toIntExact(monthMetrics.totalOutpatientVisits()));
        entity.setEmergencyVisitsCount(Math.toIntExact(monthMetrics.emergencyVisits()));
        entity.setTotalInpatientAdmissions(Math.toIntExact(monthMetrics.totalInpatientAdmissions()));
        entity.setBedOccupancyRate(toBigDecimalOrFallback(monthMetrics.bedOccupancyRate(), entity.getBedOccupancyRate()));
        entity.setAvgLengthOfStayDays(
                toBigDecimalOrFallback(monthMetrics.averageLengthOfStayDays(), entity.getAvgLengthOfStayDays()));
        entity.setTopDiseasesJson(objectMapper.writeValueAsString(monthMetrics.topDiseases()));
        entity.setTotalPrescriptions(Math.toIntExact(monthMetrics.totalLockedPrescriptions()));
        entity.setSafetyOverrideCount(Math.toIntExact(monthMetrics.safetyOverrideCount()));
        entity.setIsClosed(isMonthClosed);
        entity.setClosedAt(isMonthClosed ? snapshotTime : null);
        operationalMetricsRepository.save(entity);
    }

    private static BigDecimal toBigDecimalOrFallback(Double value, BigDecimal fallback) {
        return value == null ? (fallback == null ? BigDecimal.ZERO : fallback) : BigDecimal.valueOf(value);
    }

    private void markReportUnavailable(String reportId, YearMonth evaluationMonth, String actorUserId) {
        transactionTemplate.executeWithoutResult(status -> {
            aiReportRepository.findById(reportId).ifPresent(report -> {
                report.setFactCheckStatus(ReportConstants.AI_STATUS_UNAVAILABLE);
                aiReportRepository.save(report);
            });
            auditRecorder.recordRefusal(actorUserId, AuditConstants.ACTION_TRIGGER_AI_REPORT,
                    AuditConstants.ENTITY_AI_REPORT, reportId,
                    AuditJson.object().put("reportMonth", evaluationMonth.toString())
                            .put("reason", ReportConstants.AI_STATUS_UNAVAILABLE).build());
        });
    }

    private YearMonth resolveEvaluationMonth(String rawMonth) {
        YearMonth currentMonth = YearMonth.from(clock.instant().atZone(AccountConstants.HOSPITAL_ZONE));
        if (rawMonth == null || rawMonth.isBlank()) {
            return currentMonth.minusMonths(1);
        }
        try {
            YearMonth parsedMonth = YearMonth.parse(rawMonth.strip());
            if (parsedMonth.isAfter(currentMonth)) {
                throw new AppException(ReportErrorCode.INVALID_REPORT_MONTH);
            }
            return parsedMonth;
        } catch (DateTimeParseException malformed) {
            throw new AppException(ReportErrorCode.INVALID_REPORT_MONTH);
        }
    }

    private int resolveCooldownMinutes() {
        return reportProperties.cooldownMinutes() <= 0
                ? DEFAULT_COOLDOWN_MINUTES
                : reportProperties.cooldownMinutes();
    }

    @Override
    @Transactional
    public AiReportCallbackResponse applyResult(String reportId, AiReportCallbackRequest request) {
        if (request == null || !isTerminalStatus(request.status())) {
            throw new AppException(ReportErrorCode.AI_REPORT_CALLBACK_INVALID);
        }
        MonthlyAiReport report = aiReportRepository.findById(reportId)
                .orElseThrow(() -> new AppException(ReportErrorCode.REPORT_UNKNOWN));
        if (request.reportMonth() != null && !request.reportMonth().isBlank()
                && !request.reportMonth().strip().equals(report.getReportMonth())) {
            throw new AppException(ReportErrorCode.AI_REPORT_CALLBACK_INVALID);
        }
        // Terminal-wins: a late or duplicated callback must not overwrite the recorded outcome.
        if (isTerminalStatus(report.getFactCheckStatus())) {
            return new AiReportCallbackResponse(false, reportId, report.getFactCheckStatus());
        }

        Instant now = clock.instant();
        report.setFactCheckStatus(request.status());
        if (hasText(request.aiInsightSummary())) {
            report.setAiInsightSummary(request.aiInsightSummary());
        }
        if (hasText(request.aiInsightFull())) {
            report.setAiInsightFull(request.aiInsightFull());
        }
        if (hasText(request.reportS3Key())) {
            report.setReportS3Key(truncate(request.reportS3Key(), 512));
        }
        if (hasText(request.executionArn())) {
            report.setPipelineExecutionArn(truncate(request.executionArn(), 256));
        }
        if (ReportConstants.AI_STATUS_VERIFIED.equals(request.status())) {
            report.setEmailDispatchedAt(now);
            report.setZaloDispatchedAt(now);
        }
        aiReportRepository.save(report);

        auditRecorder.record(null, AuditConstants.ACTION_UPDATE, AuditConstants.ENTITY_AI_REPORT, reportId,
                AuditJson.object().put("status", request.status())
                        .put("attempts", request.attempts() == null ? 0 : request.attempts())
                        .put("mismatchCount", request.mismatchCount() == null ? 0 : request.mismatchCount())
                        .build());
        return new AiReportCallbackResponse(true, reportId, request.status());
    }

    private static boolean isTerminalStatus(String status) {
        return ReportConstants.AI_STATUS_VERIFIED.equals(status) || ReportConstants.AI_STATUS_FAILED.equals(status);
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private static String truncate(String value, int maxLength) {
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }
}
