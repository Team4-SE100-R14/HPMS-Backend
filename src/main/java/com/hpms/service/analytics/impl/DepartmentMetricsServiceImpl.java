package com.hpms.service.analytics.impl;

import com.hpms.constant.AccountConstants;
import com.hpms.repository.report.MonthlyMetricsRepository;
import com.hpms.service.analytics.DepartmentMetrics;
import com.hpms.service.analytics.DepartmentMetricsService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * Reads the four per-department aggregates of a month and merges them by department code.
 *
 * <p>Outpatient visits are attributed to the department of the treating doctor, inpatient admissions to the
 * admitting department, and bed occupancy to the admitting department. Every figure stays an aggregate: no patient
 * identifier is selected.
 */
@Service
public class DepartmentMetricsServiceImpl implements DepartmentMetricsService {

    private static final ZoneId ZONE = AccountConstants.HOSPITAL_ZONE;

    private final MonthlyMetricsRepository repository;
    private final Clock clock;

    public DepartmentMetricsServiceImpl(MonthlyMetricsRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true, isolation = Isolation.READ_COMMITTED)
    public List<DepartmentMetrics> generate(YearMonth month) {
        Instant start = month.atDay(1).atStartOfDay(ZONE).toInstant();
        Instant end = month.plusMonths(1).atDay(1).atStartOfDay(ZONE).toInstant();
        Instant now = clock.instant();

        Map<String, Long> visits = new LinkedHashMap<>();
        for (MonthlyMetricsRepository.DepartmentVisitRow row : repository.visitsByDepartment(start, end)) {
            visits.put(row.getDepartmentCode(), value(row.getOutpatientVisits()));
        }

        Map<String, Long> admissions = new LinkedHashMap<>();
        for (MonthlyMetricsRepository.DepartmentInpatientRow row : repository.inpatientsByDepartment(start, end)) {
            admissions.put(row.getDepartmentCode(), value(row.getInpatientAdmissions()));
        }

        Map<String, double[]> beds = new LinkedHashMap<>();
        for (MonthlyMetricsRepository.DepartmentBedRow row : repository.bedsByDepartment(start, end, now)) {
            beds.put(row.getDepartmentCode(),
                    new double[]{value(row.getTotalBeds()), row.getOccupiedBedDays() == null ? 0.0 : row.getOccupiedBedDays()});
        }

        TreeSet<String> codes = new TreeSet<>();
        codes.addAll(visits.keySet());
        codes.addAll(admissions.keySet());
        codes.addAll(beds.keySet());

        int daysInMonth = month.lengthOfMonth();
        List<DepartmentMetrics> rows = new ArrayList<>(codes.size());
        for (String code : codes) {
            long totalBeds = (long) beds.getOrDefault(code, new double[]{0, 0})[0];
            double occupiedBedDays = beds.getOrDefault(code, new double[]{0, 0})[1];
            double occupancy = totalBeds == 0
                    ? 0.0
                    : round(occupiedBedDays * 100.0 / (totalBeds * daysInMonth));
            long occupiedBeds = totalBeds == 0 ? 0 : Math.round((float) (occupiedBedDays / daysInMonth));
            rows.add(new DepartmentMetrics(
                    code,
                    visits.getOrDefault(code, 0L),
                    admissions.getOrDefault(code, 0L),
                    totalBeds,
                    occupiedBeds,
                    occupancy));
        }
        return rows;
    }

    private static long value(Long value) {
        return value == null ? 0 : value;
    }

    private static double round(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).doubleValue();
    }
}
