package com.hpms.service.analytics.impl;

import com.hpms.constant.AccountConstants;
import com.hpms.constant.ReportConstants;
import com.hpms.dto.response.analytics.MonthlyMetricsReportResponse;
import com.hpms.dto.response.analytics.MonthlyMetricsResponse;
import com.hpms.dto.response.analytics.MonthlyMetricsResponse.DispositionBreakdown;
import com.hpms.dto.response.analytics.MonthlyMetricsResponse.TopDiseaseMetric;
import com.hpms.exception.AppException;
import com.hpms.exception.ReportErrorCode;
import com.hpms.repository.report.IcdFrequencyReportRepository;
import com.hpms.repository.report.IcdFrequencyReportRepository.RankRow;
import com.hpms.repository.report.MonthlyMetricsRepository;
import com.hpms.repository.report.MonthlyMetricsRepository.BedRow;
import com.hpms.repository.report.MonthlyMetricsRepository.InpatientRow;
import com.hpms.repository.report.MonthlyMetricsRepository.MedicationRow;
import com.hpms.repository.report.MonthlyMetricsRepository.VisitRow;
import com.hpms.service.analytics.AiReportLimits;
import com.hpms.service.analytics.MonthlyMetricsService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Builds the monthly metrics with one read-only transaction, so all figures of a report come from the same snapshot.
 * The evaluation month is normally the previous calendar month; the metric of a month is calculated from the rows of
 * that month, never from the current state of a later one.
 */
@Service
public class MonthlyMetricsServiceImpl implements MonthlyMetricsService {

    private static final String ZONE = AccountConstants.HOSPITAL_ZONE.getId();

    private final MonthlyMetricsRepository repository;
    private final IcdFrequencyReportRepository icdRepository;
    private final Clock clock;

    public MonthlyMetricsServiceImpl(MonthlyMetricsRepository repository, IcdFrequencyReportRepository icdRepository,
                                     Clock clock) {
        this.repository = repository;
        this.icdRepository = icdRepository;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true, isolation = Isolation.READ_COMMITTED)
    public MonthlyMetricsReportResponse generate(List<String> months) {
        return report(requestedMonths(months), ReportConstants.AI_REPORT_TOP_DISEASES);
    }

    @Override
    @Transactional(readOnly = true, isolation = Isolation.READ_COMMITTED)
    public MonthlyMetricsReportResponse generate(List<String> months, int topDiseases) {
        return report(requestedMonths(months), AiReportLimits.topDiseases(topDiseases));
    }

    @Override
    @Transactional(readOnly = true, isolation = Isolation.READ_COMMITTED)
    public MonthlyMetricsReportResponse generateForEvaluationMonth(YearMonth evaluationMonth) {
        return generateForEvaluationMonth(evaluationMonth, ReportConstants.AI_REPORT_MONTHS,
                ReportConstants.AI_REPORT_TOP_DISEASES);
    }

    @Override
    @Transactional(readOnly = true, isolation = Isolation.READ_COMMITTED)
    public MonthlyMetricsReportResponse generateForEvaluationMonth(YearMonth evaluationMonth, int monthsCount,
                                                                   int topDiseases) {
        if (evaluationMonth == null || evaluationMonth.isAfter(currentMonth())) {
            throw new AppException(ReportErrorCode.INVALID_REPORT_MONTH);
        }
        int window = AiReportLimits.monthsCount(monthsCount);
        List<YearMonth> months = new ArrayList<>(window);
        for (int back = 0; back < window; back++) {
            months.add(evaluationMonth.minusMonths(back));
        }
        return report(months, AiReportLimits.topDiseases(topDiseases));
    }

    /** The requested months, validated, newest first. */
    private List<YearMonth> requestedMonths(List<String> months) {
        if (months == null || months.isEmpty()) {
            List<YearMonth> defaults = new ArrayList<>();
            YearMonth latestCompleted = currentMonth().minusMonths(1);
            for (int back = 0; back < ReportConstants.AI_REPORT_MONTHS; back++) {
                defaults.add(latestCompleted.minusMonths(back));
            }
            return defaults;
        }
        if (months.size() > ReportConstants.AI_REPORT_MAX_MONTHS) {
            throw new AppException(ReportErrorCode.INVALID_REPORT_MONTH);
        }
        YearMonth current = currentMonth();
        Set<YearMonth> seen = new HashSet<>();
        List<YearMonth> requested = new ArrayList<>();
        for (String raw : months) {
            YearMonth month;
            try {
                month = YearMonth.parse(raw == null ? "" : raw.strip());
            } catch (DateTimeParseException malformed) {
                throw new AppException(ReportErrorCode.INVALID_REPORT_MONTH);
            }
            if (month.isAfter(current) || !seen.add(month)) {
                throw new AppException(ReportErrorCode.INVALID_REPORT_MONTH);
            }
            requested.add(month);
        }
        requested.sort((left, right) -> right.compareTo(left));
        return requested;
    }

    private MonthlyMetricsReportResponse report(List<YearMonth> months, int topDiseases) {
        Instant now = clock.instant();
        List<MonthData> data = new ArrayList<>(months.size());
        for (YearMonth month : months) {
            data.add(read(month, now));
        }
        List<MonthlyMetricsResponse> responses = new ArrayList<>(data.size());
        for (int index = 0; index < data.size(); index++) {
            MonthData current = data.get(index);
            Map<String, Long> previous = index + 1 < data.size() ? data.get(index + 1).diseaseCounts() : Map.of();
            responses.add(toResponse(current, previous, topDiseases));
        }
        YearMonth newest = months.get(0);
        YearMonth oldest = months.get(months.size() - 1);
        return new MonthlyMetricsReportResponse(newest.toString(), oldest + ".." + newest, now, responses);
    }

    private MonthData read(YearMonth month, Instant now) {
        Instant start = month.atDay(1).atStartOfDay(AccountConstants.HOSPITAL_ZONE).toInstant();
        Instant end = month.plusMonths(1).atDay(1).atStartOfDay(AccountConstants.HOSPITAL_ZONE).toInstant();
        List<RankRow> ranking = icdRepository.ranking(start, end, ZONE, null, null, null,
                ReportConstants.AI_REPORT_COMPARISON_DEPTH);
        long validCases = icdRepository.counts(start, end, ZONE, null, null, null).getValid();
        Map<String, Long> diseaseCounts = new LinkedHashMap<>();
        for (RankRow row : ranking) {
            diseaseCounts.put(row.getCode(), row.getTotal());
        }
        return new MonthData(month, repository.visits(start, end), repository.inpatients(start, end),
                repository.beds(start, end, now), repository.medications(start, end), ranking, validCases,
                diseaseCounts);
    }

    private MonthlyMetricsResponse toResponse(MonthData data, Map<String, Long> previousDiseases, int topDiseases) {
        VisitRow visits = data.visits();
        InpatientRow inpatients = data.inpatients();
        BedRow beds = data.beds();
        MedicationRow medications = data.medications();
        List<TopDiseaseMetric> top = new ArrayList<>(topDiseases);
        for (RankRow row : data.ranking()) {
            if (top.size() == topDiseases) {
                break;
            }
            top.add(new TopDiseaseMetric(row.getCode(), row.getName(), row.getTotal(),
                    percent(row.getTotal(), data.validCases()),
                    change(row.getTotal(), previousDiseases.get(row.getCode()))));
        }
        return new MonthlyMetricsResponse(
                data.month().toString(),
                visit(visits::getTotal),
                visit(visits::getEmergency),
                visit(visits::getNonEmergency),
                new DispositionBreakdown(visit(visits::getDischargedHome), visit(visits::getAdmitted),
                        visit(visits::getTransferred), visit(visits::getUnclassified)),
                visit(inpatients::getAdmissions),
                visit(inpatients::getDischarges),
                occupancy(beds, data.month()),
                round(inpatients.getAverageStayDays()),
                visit(beds::getMaintenanceEvents),
                List.copyOf(top),
                visit(medications::getLockedPrescriptions),
                visit(medications::getSafetyOverrides));
    }

    /** Percent of the usable bed-days of the month; null when the hospital has no inpatient bed. */
    private static Double occupancy(BedRow beds, YearMonth month) {
        long totalBeds = visit(beds::getTotalBeds);
        if (totalBeds == 0) {
            return null;
        }
        double occupied = beds.getOccupiedBedDays() == null ? 0 : beds.getOccupiedBedDays();
        return round(occupied * 100.0 / (totalBeds * month.lengthOfMonth()));
    }

    private static double percent(long cases, long validCases) {
        return validCases == 0 ? 0 : round(cases * 100.0 / validCases);
    }

    /** Month-over-month change; null when the code had no case in the previous month. */
    private static Double change(long cases, Long previous) {
        return previous == null || previous == 0 ? null : round((cases - previous) * 100.0 / previous);
    }

    private static long visit(java.util.function.Supplier<Long> value) {
        Long count = value.get();
        return count == null ? 0 : count;
    }

    private static Double round(Double value) {
        return value == null ? null : BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).doubleValue();
    }

    private static double round(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).doubleValue();
    }

    private YearMonth currentMonth() {
        return YearMonth.from(clock.instant().atZone(AccountConstants.HOSPITAL_ZONE));
    }

    private record MonthData(YearMonth month, VisitRow visits, InpatientRow inpatients, BedRow beds,
                             MedicationRow medications, List<RankRow> ranking, long validCases,
                             Map<String, Long> diseaseCounts) {
    }
}
