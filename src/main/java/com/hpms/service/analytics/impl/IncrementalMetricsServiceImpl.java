package com.hpms.service.analytics.impl;

import com.hpms.constant.AccountConstants;
import com.hpms.constant.ReportConstants;
import com.hpms.dto.response.analytics.MonthlyMetricsReportResponse;
import com.hpms.dto.response.analytics.MonthlyMetricsResponse;
import com.hpms.service.analytics.IncrementalMetricsService;
import com.hpms.service.analytics.MonthlyMetricsService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reuses {@link MonthlyMetricsService} so the data lake and the on-demand AI report always describe the same months
 * with the same figures. Only the last {@link ReportConstants#AI_REPORT_MONTHS} completed months are exposed.
 */
@Service
public class IncrementalMetricsServiceImpl implements IncrementalMetricsService {

    private static final ZoneId HOSPITAL_ZONE = AccountConstants.HOSPITAL_ZONE;

    private final MonthlyMetricsService monthlyMetricsService;
    private final Clock clock;

    public IncrementalMetricsServiceImpl(MonthlyMetricsService monthlyMetricsService, Clock clock) {
        this.monthlyMetricsService = monthlyMetricsService;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true, isolation = Isolation.READ_COMMITTED)
    public List<Map<String, Object>> extract(Instant since) {
        YearMonth latestCompletedMonth = YearMonth.from(clock.instant().atZone(HOSPITAL_ZONE)).minusMonths(1);
        List<String> targetMonths = new ArrayList<>(ReportConstants.AI_REPORT_MONTHS);
        for (int monthsBack = 0; monthsBack < ReportConstants.AI_REPORT_MONTHS; monthsBack++) {
            targetMonths.add(latestCompletedMonth.minusMonths(monthsBack).toString());
        }

        MonthlyMetricsReportResponse compiledReport = monthlyMetricsService.generate(targetMonths);
        Instant extractedAt = clock.instant();
        List<Map<String, Object>> lakehouseRecords = new ArrayList<>();
        // generate() answers newest first; the lakehouse prefers chronological order
        List<MonthlyMetricsResponse> chronologicalMonths = new ArrayList<>(compiledReport.months());
        chronologicalMonths.sort((left, right) -> left.reportMonth().compareTo(right.reportMonth()));

        for (MonthlyMetricsResponse monthMetrics : chronologicalMonths) {
            YearMonth reportPeriod = YearMonth.parse(monthMetrics.reportMonth());
            Instant nextMonthStart = reportPeriod.plusMonths(1).atDay(1).atStartOfDay(HOSPITAL_ZONE).toInstant();
            if (since != null && !nextMonthStart.isAfter(since)) {
                continue;
            }
            lakehouseRecords.add(toLakehouseRecord(monthMetrics, reportPeriod, extractedAt));
        }
        return lakehouseRecords;
    }

    private static Map<String, Object> toLakehouseRecord(MonthlyMetricsResponse monthMetrics,
                                                         YearMonth reportPeriod,
                                                         Instant extractedAt) {
        // LinkedHashMap keeps a stable, readable key order in the Bronze JSON object
        Map<String, Object> record = new LinkedHashMap<>();
        record.put("record_id", "ALL-" + reportPeriod);
        record.put("record_date", reportPeriod.atEndOfMonth().toString());
        record.put("department_code", "ALL");
        record.put("outpatient_visits", monthMetrics.totalOutpatientVisits());
        record.put("inpatient_admissions", monthMetrics.totalInpatientAdmissions());
        // The backend aggregates hospital-wide and does not track bed inventory, stock-outs or revenue; the Data
        // Quality gate only needs a plausible occupancy rate, so the unused columns are zeroed.
        record.put("bed_capacity", 0L);
        record.put("occupied_beds", 0L);
        record.put("occupancy_rate_pct", monthMetrics.bedOccupancyRate() == null ? 0.0 : monthMetrics.bedOccupancyRate());
        record.put("medication_stockout_count", 0L);
        record.put("revenue_vnd", 0.0);
        record.put("updated_at", extractedAt.toString());
        return record;
    }
}
