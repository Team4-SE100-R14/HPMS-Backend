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

    private static final String HOSPITAL_TIME_ZONE_ID = AccountConstants.HOSPITAL_ZONE.getId();

    private final MonthlyMetricsRepository monthlyMetricsRepository;
    private final IcdFrequencyReportRepository icdFrequencyRepository;
    private final Clock clock;

    public MonthlyMetricsServiceImpl(MonthlyMetricsRepository monthlyMetricsRepository,
                                     IcdFrequencyReportRepository icdFrequencyRepository,
                                     Clock clock) {
        this.monthlyMetricsRepository = monthlyMetricsRepository;
        this.icdFrequencyRepository = icdFrequencyRepository;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true, isolation = Isolation.READ_COMMITTED)
    public MonthlyMetricsReportResponse generate(List<String> months) {
        return buildMonthlyMetricsReport(
                parseAndValidateRequestedMonths(months),
                ReportConstants.AI_REPORT_TOP_DISEASES);
    }

    @Override
    @Transactional(readOnly = true, isolation = Isolation.READ_COMMITTED)
    public MonthlyMetricsReportResponse generate(List<String> months, int topDiseases) {
        return buildMonthlyMetricsReport(
                parseAndValidateRequestedMonths(months),
                AiReportLimits.validateTopDiseasesLimit(topDiseases));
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
        if (evaluationMonth == null || evaluationMonth.isAfter(currentHospitalMonth())) {
            throw new AppException(ReportErrorCode.INVALID_REPORT_MONTH);
        }
        int monthsToInclude = AiReportLimits.validateMonthsCount(monthsCount);
        List<YearMonth> targetMonths = new ArrayList<>(monthsToInclude);
        for (int monthsBack = 0; monthsBack < monthsToInclude; monthsBack++) {
            targetMonths.add(evaluationMonth.minusMonths(monthsBack));
        }
        return buildMonthlyMetricsReport(targetMonths, AiReportLimits.validateTopDiseasesLimit(topDiseases));
    }

    /** The requested months, validated, newest first. */
    private List<YearMonth> parseAndValidateRequestedMonths(List<String> rawMonths) {
        if (rawMonths == null || rawMonths.isEmpty()) {
            List<YearMonth> defaultMonths = new ArrayList<>();
            YearMonth latestCompletedMonth = currentHospitalMonth().minusMonths(1);
            for (int monthsBack = 0; monthsBack < ReportConstants.AI_REPORT_MONTHS; monthsBack++) {
                defaultMonths.add(latestCompletedMonth.minusMonths(monthsBack));
            }
            return defaultMonths;
        }
        if (rawMonths.size() > ReportConstants.AI_REPORT_MAX_MONTHS) {
            throw new AppException(ReportErrorCode.INVALID_REPORT_MONTH);
        }
        YearMonth currentMonth = currentHospitalMonth();
        Set<YearMonth> seenMonths = new HashSet<>();
        List<YearMonth> validatedMonths = new ArrayList<>();
        for (String rawMonthText : rawMonths) {
            YearMonth parsedMonth;
            try {
                parsedMonth = YearMonth.parse(rawMonthText == null ? "" : rawMonthText.strip());
            } catch (DateTimeParseException malformed) {
                throw new AppException(ReportErrorCode.INVALID_REPORT_MONTH);
            }
            if (parsedMonth.isAfter(currentMonth) || !seenMonths.add(parsedMonth)) {
                throw new AppException(ReportErrorCode.INVALID_REPORT_MONTH);
            }
            validatedMonths.add(parsedMonth);
        }
        validatedMonths.sort((left, right) -> right.compareTo(left));
        return validatedMonths;
    }

    private MonthlyMetricsReportResponse buildMonthlyMetricsReport(List<YearMonth> targetMonths,
                                                                   int topDiseasesLimit) {
        Instant generatedAt = clock.instant();
        List<MonthMetricsSnapshot> monthlySnapshots = new ArrayList<>(targetMonths.size());
        for (YearMonth targetMonth : targetMonths) {
            monthlySnapshots.add(loadMetricsForMonth(targetMonth, generatedAt));
        }
        List<MonthlyMetricsResponse> monthlyResponses = new ArrayList<>(monthlySnapshots.size());
        for (int index = 0; index < monthlySnapshots.size(); index++) {
            MonthMetricsSnapshot currentSnapshot = monthlySnapshots.get(index);
            Map<String, Long> previousMonthDiseaseCounts = index + 1 < monthlySnapshots.size()
                    ? monthlySnapshots.get(index + 1).diseaseCountsByCode()
                    : Map.of();
            monthlyResponses.add(mapToMonthlyMetricsResponse(
                    currentSnapshot, previousMonthDiseaseCounts, topDiseasesLimit));
        }
        YearMonth latestMonth = targetMonths.get(0);
        YearMonth earliestMonth = targetMonths.get(targetMonths.size() - 1);
        return new MonthlyMetricsReportResponse(
                latestMonth.toString(),
                earliestMonth + ".." + latestMonth,
                generatedAt,
                monthlyResponses);
    }

    private MonthMetricsSnapshot loadMetricsForMonth(YearMonth targetMonth, Instant referenceTime) {
        Instant monthStart = targetMonth.atDay(1).atStartOfDay(AccountConstants.HOSPITAL_ZONE).toInstant();
        Instant nextMonthStart = targetMonth.plusMonths(1).atDay(1).atStartOfDay(AccountConstants.HOSPITAL_ZONE).toInstant();
        List<RankRow> diseaseRankings = icdFrequencyRepository.ranking(
                monthStart, nextMonthStart, HOSPITAL_TIME_ZONE_ID, null, null, null,
                ReportConstants.AI_REPORT_COMPARISON_DEPTH);
        long totalValidDiseaseCases = icdFrequencyRepository.counts(
                monthStart, nextMonthStart, HOSPITAL_TIME_ZONE_ID, null, null, null).getValid();
        Map<String, Long> diseaseCountsByCode = new LinkedHashMap<>();
        for (RankRow rankRow : diseaseRankings) {
            diseaseCountsByCode.put(rankRow.getCode(), rankRow.getTotal());
        }
        return new MonthMetricsSnapshot(
                targetMonth,
                monthlyMetricsRepository.visits(monthStart, nextMonthStart),
                monthlyMetricsRepository.inpatients(monthStart, nextMonthStart),
                monthlyMetricsRepository.beds(monthStart, nextMonthStart, referenceTime),
                monthlyMetricsRepository.medications(monthStart, nextMonthStart),
                diseaseRankings,
                totalValidDiseaseCases,
                diseaseCountsByCode);
    }

    private MonthlyMetricsResponse mapToMonthlyMetricsResponse(MonthMetricsSnapshot snapshot,
                                                               Map<String, Long> previousMonthDiseaseCounts,
                                                               int topDiseasesLimit) {
        VisitRow visitMetrics = snapshot.visitMetrics();
        InpatientRow inpatientMetrics = snapshot.inpatientMetrics();
        BedRow bedMetrics = snapshot.bedMetrics();
        MedicationRow medicationMetrics = snapshot.medicationMetrics();
        List<TopDiseaseMetric> topDiseaseMetrics = new ArrayList<>(topDiseasesLimit);
        for (RankRow rankRow : snapshot.diseaseRankings()) {
            if (topDiseaseMetrics.size() == topDiseasesLimit) {
                break;
            }
            topDiseaseMetrics.add(new TopDiseaseMetric(
                    rankRow.getCode(),
                    rankRow.getName(),
                    rankRow.getTotal(),
                    calculatePercentageShare(rankRow.getTotal(), snapshot.totalValidDiseaseCases()),
                    calculateMonthOverMonthChangePercent(
                            rankRow.getTotal(), previousMonthDiseaseCounts.get(rankRow.getCode()))));
        }
        return new MonthlyMetricsResponse(
                snapshot.month().toString(),
                zeroIfNull(visitMetrics::getTotal),
                zeroIfNull(visitMetrics::getEmergency),
                zeroIfNull(visitMetrics::getNonEmergency),
                new DispositionBreakdown(
                        zeroIfNull(visitMetrics::getDischargedHome),
                        zeroIfNull(visitMetrics::getAdmitted),
                        zeroIfNull(visitMetrics::getTransferred),
                        zeroIfNull(visitMetrics::getUnclassified)),
                zeroIfNull(inpatientMetrics::getAdmissions),
                zeroIfNull(inpatientMetrics::getDischarges),
                calculateBedOccupancyRatePercent(bedMetrics, snapshot.month()),
                roundToTwoDecimals(inpatientMetrics.getAverageStayDays()),
                zeroIfNull(bedMetrics::getMaintenanceEvents),
                List.copyOf(topDiseaseMetrics),
                zeroIfNull(medicationMetrics::getLockedPrescriptions),
                zeroIfNull(medicationMetrics::getSafetyOverrides));
    }

    /** Percent of the usable bed-days of the month; null when the hospital has no inpatient bed. */
    private static Double calculateBedOccupancyRatePercent(BedRow bedMetrics, YearMonth targetMonth) {
        long totalInpatientBeds = zeroIfNull(bedMetrics::getTotalBeds);
        if (totalInpatientBeds == 0) {
            return null;
        }
        double occupiedBedDays = bedMetrics.getOccupiedBedDays() == null ? 0 : bedMetrics.getOccupiedBedDays();
        return roundToTwoDecimals(occupiedBedDays * 100.0 / (totalInpatientBeds * targetMonth.lengthOfMonth()));
    }

    private static double calculatePercentageShare(long diseaseCases, long totalValidCases) {
        return totalValidCases == 0 ? 0 : roundToTwoDecimals(diseaseCases * 100.0 / totalValidCases);
    }

    /** Month-over-month change; null when the code had no case in the previous month. */
    private static Double calculateMonthOverMonthChangePercent(long currentMonthCases, Long previousMonthCases) {
        return previousMonthCases == null || previousMonthCases == 0
                ? null
                : roundToTwoDecimals((currentMonthCases - previousMonthCases) * 100.0 / previousMonthCases);
    }

    private static long zeroIfNull(java.util.function.Supplier<Long> countSupplier) {
        Long count = countSupplier.get();
        return count == null ? 0 : count;
    }

    private static Double roundToTwoDecimals(Double value) {
        return value == null ? null : BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).doubleValue();
    }

    private static double roundToTwoDecimals(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).doubleValue();
    }

    private YearMonth currentHospitalMonth() {
        return YearMonth.from(clock.instant().atZone(AccountConstants.HOSPITAL_ZONE));
    }

    private record MonthMetricsSnapshot(YearMonth month, VisitRow visitMetrics, InpatientRow inpatientMetrics,
                                        BedRow bedMetrics, MedicationRow medicationMetrics,
                                        List<RankRow> diseaseRankings, long totalValidDiseaseCases,
                                        Map<String, Long> diseaseCountsByCode) {
    }
}
