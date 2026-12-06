package com.hpms.service.analytics.impl;

import com.hpms.constant.AccountConstants;
import com.hpms.constant.AuditConstants;
import com.hpms.constant.ReportConstants;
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

    private final MonthlyMetricsService monthlyMetrics;
    private final AiReportCooldownStore cooldownStore;
    private final AiReportDispatcher dispatcher;
    private final MonthlyOperationalMetricsRepository metricsRepository;
    private final MonthlyAiReportRepository aiReportRepository;
    private final MedicalStaffRepository staffRepository;
    private final AccountAuditRecorder audit;
    private final ObjectMapper objectMapper;
    private final AiReportProperties properties;
    private final Clock clock;
    private final TransactionTemplate transaction;
    private final AiReportRecipientService recipientService;

    @Autowired
    public AiReportServiceImpl(MonthlyMetricsService monthlyMetrics, AiReportCooldownStore cooldownStore,
                               AiReportDispatcher dispatcher,
                               MonthlyOperationalMetricsRepository metricsRepository,
                               MonthlyAiReportRepository aiReportRepository, MedicalStaffRepository staffRepository,
                               AccountAuditRecorder audit, ObjectMapper objectMapper, AiReportProperties properties,
                               Clock clock, PlatformTransactionManager transactionManager,
                               AiReportRecipientService recipientService) {
        this.monthlyMetrics = monthlyMetrics;
        this.cooldownStore = cooldownStore;
        this.dispatcher = dispatcher;
        this.metricsRepository = metricsRepository;
        this.aiReportRepository = aiReportRepository;
        this.staffRepository = staffRepository;
        this.audit = audit;
        this.objectMapper = objectMapper;
        this.properties = properties;
        this.clock = clock;
        this.transaction = new TransactionTemplate(transactionManager);
        this.recipientService = recipientService;
    }

    /** Backwards-compatible constructor for unit tests that do not configure recipients. */
    public AiReportServiceImpl(MonthlyMetricsService monthlyMetrics, AiReportCooldownStore cooldownStore,
                               AiReportDispatcher dispatcher,
                               MonthlyOperationalMetricsRepository metricsRepository,
                               MonthlyAiReportRepository aiReportRepository, MedicalStaffRepository staffRepository,
                               AccountAuditRecorder audit, ObjectMapper objectMapper, AiReportProperties properties,
                               Clock clock, PlatformTransactionManager transactionManager) {
        this(monthlyMetrics, cooldownStore, dispatcher, metricsRepository, aiReportRepository, staffRepository,
                audit, objectMapper, properties, clock, transactionManager, null);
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
        int window = AiReportLimits.monthsCount(monthsCount);
        int diseases = AiReportLimits.topDiseases(topDiseases);
        YearMonth evaluation = evaluationMonth(month);
        String validatedCompareMonth = null;
        Integer validatedCompareWindow = null;
        if (compareMonth != null && !compareMonth.isBlank()) {
            validatedCompareMonth = evaluationMonth(compareMonth).toString();
            validatedCompareWindow = compareMonthsCount == null ? window : AiReportLimits.monthsCount(compareMonthsCount);
        }
        Duration cooldown = Duration.ofMinutes(cooldownMinutes());
        if (!cooldownStore.acquire(evaluation.toString(), cooldown)) {
            throw new AppException(ReportErrorCode.AI_REPORT_COOLDOWN);
        }

        MonthlyMetricsReportResponse metrics =
                monthlyMetrics.generateForEvaluationMonth(evaluation, window, diseases);
        Instant now = clock.instant();
        String reportId = "air_" + UUID.randomUUID();
        String staffId = staffRepository.findStaffIdByAccountId(actorUserId).orElse(null);
        record(reportId, evaluation, metrics, now, actorUserId, staffId, window, diseases);

        List<String> emails = recipientService == null ? List.of() : recipientService.activeEmails();
        List<String> telegramChatIds = recipientService == null ? List.of() : recipientService.activeTelegramChatIds();
        boolean dispatched = dispatcher.dispatch(new AiReportDispatch(reportId, evaluation.toString(),
                metrics.comparisonPeriod(), now, ReportConstants.AI_TRIGGER_MANUAL, metrics,
                window, validatedCompareMonth, validatedCompareWindow, emails, telegramChatIds));
        if (!dispatched) {
            markUnavailable(reportId, evaluation, actorUserId);
        }
        return new AiReportTriggerResponse(reportId, evaluation.toString(), metrics.comparisonPeriod(), now,
                ReportConstants.AI_TRIGGER_MANUAL,
                dispatched ? ReportConstants.AI_STATUS_PENDING : ReportConstants.AI_STATUS_UNAVAILABLE,
                dispatched, now.plus(cooldown),
                dispatched ? ReportConstants.MSG_AI_TRIGGER_ACCEPTED : ReportConstants.MSG_AI_SUMMARY_UNAVAILABLE,
                ReportConstants.AI_REPORT_DISCLAIMER);
    }

    /** Snapshots the chosen months, records the run and writes its audit entry in one transaction. */
    private void record(String reportId, YearMonth evaluation, MonthlyMetricsReportResponse metrics, Instant now,
                        String actorUserId, String staffId, int monthsCount, int topDiseases) {
        transaction.executeWithoutResult(status -> {
            for (MonthlyMetricsResponse month : metrics.months()) {
                upsertMetrics(month, now);
            }
            aiReportRepository.save(MonthlyAiReport.builder()
                    .reportId(reportId)
                    .reportMonth(evaluation.toString())
                    .comparisonPeriod(metrics.comparisonPeriod())
                    .inputMetricsSnapshot(objectMapper.writeValueAsString(metrics))
                    .factCheckStatus(ReportConstants.AI_STATUS_PENDING)
                    .triggerMode(ReportConstants.AI_TRIGGER_MANUAL)
                    .triggeredByAdmin(staffId == null ? null : staffRepository.getReferenceById(staffId))
                    .generatedAt(now)
                    .build());
            audit.record(actorUserId, AuditConstants.ACTION_TRIGGER_AI_REPORT, AuditConstants.ENTITY_AI_REPORT,
                    reportId, AuditJson.object().put("reportMonth", evaluation.toString())
                            .put("comparisonPeriod", metrics.comparisonPeriod())
                            .put("triggerMode", ReportConstants.AI_TRIGGER_MANUAL)
                            .put("monthsCount", monthsCount)
                            .put("topDiseases", topDiseases).build());
        });
    }

    private void upsertMetrics(MonthlyMetricsResponse month, Instant now) {
        MonthlyOperationalMetrics entity = metricsRepository.findByReportMonth(month.reportMonth())
                .orElseGet(() -> MonthlyOperationalMetrics.builder()
                        .metricId("mom_" + UUID.randomUUID())
                        .reportMonth(month.reportMonth())
                        .createdAt(now)
                        .build());
        YearMonth reportMonth = YearMonth.parse(month.reportMonth());
        boolean closed = reportMonth.isBefore(YearMonth.from(now.atZone(AccountConstants.HOSPITAL_ZONE)));
        entity.setTotalOutpatientVisits(Math.toIntExact(month.totalOutpatientVisits()));
        entity.setEmergencyVisitsCount(Math.toIntExact(month.emergencyVisits()));
        entity.setTotalInpatientAdmissions(Math.toIntExact(month.totalInpatientAdmissions()));
        entity.setBedOccupancyRate(decimal(month.bedOccupancyRate(), entity.getBedOccupancyRate()));
        entity.setAvgLengthOfStayDays(decimal(month.averageLengthOfStayDays(), entity.getAvgLengthOfStayDays()));
        entity.setTopDiseasesJson(objectMapper.writeValueAsString(month.topDiseases()));
        entity.setTotalPrescriptions(Math.toIntExact(month.totalLockedPrescriptions()));
        entity.setSafetyOverrideCount(Math.toIntExact(month.safetyOverrideCount()));
        entity.setIsClosed(closed);
        entity.setClosedAt(closed ? now : null);
        metricsRepository.save(entity);
    }

    private static BigDecimal decimal(Double value, BigDecimal fallback) {
        return value == null ? (fallback == null ? BigDecimal.ZERO : fallback) : BigDecimal.valueOf(value);
    }

    private void markUnavailable(String reportId, YearMonth evaluation, String actorUserId) {
        transaction.executeWithoutResult(status -> {
            aiReportRepository.findById(reportId).ifPresent(report -> {
                report.setFactCheckStatus(ReportConstants.AI_STATUS_UNAVAILABLE);
                aiReportRepository.save(report);
            });
            audit.recordRefusal(actorUserId, AuditConstants.ACTION_TRIGGER_AI_REPORT,
                    AuditConstants.ENTITY_AI_REPORT, reportId,
                    AuditJson.object().put("reportMonth", evaluation.toString())
                            .put("reason", ReportConstants.AI_STATUS_UNAVAILABLE).build());
        });
    }

    private YearMonth evaluationMonth(String month) {
        YearMonth current = YearMonth.from(clock.instant().atZone(AccountConstants.HOSPITAL_ZONE));
        if (month == null || month.isBlank()) {
            return current.minusMonths(1);
        }
        try {
            YearMonth parsed = YearMonth.parse(month.strip());
            if (parsed.isAfter(current)) {
                throw new AppException(ReportErrorCode.INVALID_REPORT_MONTH);
            }
            return parsed;
        } catch (DateTimeParseException malformed) {
            throw new AppException(ReportErrorCode.INVALID_REPORT_MONTH);
        }
    }

    private int cooldownMinutes() {
        return properties.cooldownMinutes() <= 0 ? DEFAULT_COOLDOWN_MINUTES : properties.cooldownMinutes();
    }
}
