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

    private static final ZoneId ZONE = AccountConstants.HOSPITAL_ZONE;

    private final MonthlyMetricsService metricsService;
    private final Clock clock;

    public IncrementalMetricsServiceImpl(MonthlyMetricsService metricsService, Clock clock) {
        this.metricsService = metricsService;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true, isolation = Isolation.READ_COMMITTED)
    public List<Map<String, Object>> extract(Instant since) {
        YearMonth latest = YearMonth.from(clock.instant().atZone(ZONE)).minusMonths(1);
        List<String> months = new ArrayList<>(ReportConstants.AI_REPORT_MONTHS);
        for (int back = 0; back < ReportConstants.AI_REPORT_MONTHS; back++) {
            months.add(latest.minusMonths(back).toString());
        }

        MonthlyMetricsReportResponse report = metricsService.generate(months);
        Instant now = clock.instant();
        List<Map<String, Object>> records = new ArrayList<>();
        // generate() answers newest first; the lakehouse prefers chronological order
        List<MonthlyMetricsResponse> chronological = new ArrayList<>(report.months());
        chronological.sort((left, right) -> left.reportMonth().compareTo(right.reportMonth()));

        for (MonthlyMetricsResponse month : chronological) {
            YearMonth period = YearMonth.parse(month.reportMonth());
            Instant monthEnd = period.plusMonths(1).atDay(1).atStartOfDay(ZONE).toInstant();
            if (since != null && !monthEnd.isAfter(since)) {
                continue;
            }
            records.add(toRecord(month, period, now));
        }
        return records;
    }

    private static Map<String, Object> toRecord(MonthlyMetricsResponse month, YearMonth period, Instant generatedAt) {
        // LinkedHashMap keeps a stable, readable key order in the Bronze JSON object
        Map<String, Object> record = new LinkedHashMap<>();
        record.put("record_id", "ALL-" + period);
        record.put("record_date", period.atEndOfMonth().toString());
        record.put("department_code", "ALL");
        record.put("outpatient_visits", month.totalOutpatientVisits());
        record.put("inpatient_admissions", month.totalInpatientAdmissions());
        // The backend aggregates hospital-wide and does not track bed inventory, stock-outs or revenue; the Data
        // Quality gate only needs a plausible occupancy rate, so the unused columns are zeroed.
        record.put("bed_capacity", 0L);
        record.put("occupied_beds", 0L);
        record.put("occupancy_rate_pct", month.bedOccupancyRate() == null ? 0.0 : month.bedOccupancyRate());
        record.put("medication_stockout_count", 0L);
        record.put("revenue_vnd", 0.0);
        record.put("updated_at", generatedAt.toString());
        return record;
    }
}
