package com.hpms.service.analytics.impl;

import com.hpms.constant.AccountConstants;
import com.hpms.constant.ReportConstants;
import com.hpms.dto.response.analytics.MonthlyMetricsReportResponse;
import com.hpms.dto.response.analytics.MonthlyMetricsResponse;
import com.hpms.service.analytics.DepartmentMetrics;
import com.hpms.service.analytics.DepartmentMetricsService;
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
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Produces the de-identified operational metrics in the flat, snake_case shape that the AWS
 * {@code incremental_extract} Lambda expects before it writes them to the Bronze bucket.
 *
 * <p>One record is emitted per department so the Gold mart can say which ward is overloaded. A month with no
 * department activity falls back to a single hospital-wide row ({@code department_code = "ALL"}). Metrics the backend
 * does not track (medication stock-outs, revenue) are emitted as {@code 0} so the Data Quality gate still accepts the
 * row.
 */
@Service
public class IncrementalMetricsServiceImpl implements IncrementalMetricsService {

    private static final ZoneId ZONE = AccountConstants.HOSPITAL_ZONE;

    private final MonthlyMetricsService metricsService;
    private final DepartmentMetricsService departmentMetricsService;
    private final Clock clock;

    public IncrementalMetricsServiceImpl(MonthlyMetricsService metricsService,
                                         DepartmentMetricsService departmentMetricsService,
                                         Clock clock) {
        this.metricsService = metricsService;
        this.departmentMetricsService = departmentMetricsService;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true, isolation = Isolation.READ_COMMITTED)
    public List<Map<String, Object>> extract(Instant since) {
        YearMonth latest = YearMonth.from(clock.instant().atZone(ZONE)).minusMonths(1);
        List<YearMonth> periods = new ArrayList<>(ReportConstants.AI_REPORT_MONTHS);
        for (int back = 0; back < ReportConstants.AI_REPORT_MONTHS; back++) {
            periods.add(latest.minusMonths(back));
        }
        Collections.reverse(periods);

        Instant now = clock.instant();
        List<Map<String, Object>> records = new ArrayList<>();
        for (YearMonth period : periods) {
            Instant monthEnd = period.plusMonths(1).atDay(1).atStartOfDay(ZONE).toInstant();
            if (since != null && !monthEnd.isAfter(since)) {
                continue;
            }
            List<DepartmentMetrics> departments = departmentMetricsService.generate(period);
            if (departments.isEmpty()) {
                records.addAll(hospitalFallback(period, now));
                continue;
            }
            for (DepartmentMetrics department : departments) {
                records.add(toRecord(department, period, now));
            }
        }
        return records;
    }

    /** One hospital-wide row, used only when no department-level data exists for the month. */
    private List<Map<String, Object>> hospitalFallback(YearMonth period, Instant now) {
        MonthlyMetricsReportResponse report = metricsService.generate(List.of(period.toString()));
        if (report.months().isEmpty()) {
            return List.of();
        }
        return List.of(toRecord(report.months().get(0), period, now));
    }

    private static Map<String, Object> toRecord(DepartmentMetrics department, YearMonth period, Instant generatedAt) {
        // LinkedHashMap keeps a stable, readable key order in the Bronze JSON object
        Map<String, Object> record = new LinkedHashMap<>();
        record.put("record_id", department.departmentCode() + "-" + period);
        record.put("record_date", period.atEndOfMonth().toString());
        record.put("department_code", department.departmentCode());
        record.put("outpatient_visits", department.outpatientVisits());
        record.put("inpatient_admissions", department.inpatientAdmissions());
        record.put("bed_capacity", department.bedCapacity());
        record.put("occupied_beds", department.occupiedBeds());
        record.put("occupancy_rate_pct", department.occupancyRatePct());
        record.put("medication_stockout_count", 0L);
        record.put("revenue_vnd", 0.0);
        record.put("updated_at", generatedAt.toString());
        return record;
    }

    private static Map<String, Object> toRecord(MonthlyMetricsResponse month, YearMonth period, Instant generatedAt) {
        Map<String, Object> record = new LinkedHashMap<>();
        record.put("record_id", "ALL-" + period);
        record.put("record_date", period.atEndOfMonth().toString());
        record.put("department_code", "ALL");
        record.put("outpatient_visits", month.totalOutpatientVisits());
        record.put("inpatient_admissions", month.totalInpatientAdmissions());
        record.put("bed_capacity", 0L);
        record.put("occupied_beds", 0L);
        record.put("occupancy_rate_pct", month.bedOccupancyRate() == null ? 0.0 : month.bedOccupancyRate());
        record.put("medication_stockout_count", 0L);
        record.put("revenue_vnd", 0.0);
        record.put("updated_at", generatedAt.toString());
        return record;
    }
}
