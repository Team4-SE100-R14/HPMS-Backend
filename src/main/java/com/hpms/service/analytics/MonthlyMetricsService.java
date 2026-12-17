package com.hpms.service.analytics;

import com.hpms.dto.response.analytics.MonthlyMetricsReportResponse;

import java.time.YearMonth;
import java.util.List;

/**
 * Compiles the de-identified monthly operational metrics of UC-REPORT-07. No patient identifier leaves this service:
 * every value is an aggregated hospital-level figure.
 */
public interface MonthlyMetricsService {

    /**
     * @param months {@code YYYY-MM} values, newest last or first; null or empty means the three months ending with
     *               the most recently completed month
     */
    MonthlyMetricsReportResponse generate(List<String> months);

    /**
     * Same as {@link #generate(List)} but with an explicit size of the diagnosis ranking.
     *
     * @param topDiseases 1..{@value com.hpms.constant.ReportConstants#AI_REPORT_MAX_TOP_DISEASES}
     */
    MonthlyMetricsReportResponse generate(List<String> months, int topDiseases);

    /** Month T together with T-1 and T-2, newest first. */
    MonthlyMetricsReportResponse generateForEvaluationMonth(YearMonth evaluationMonth);

    /**
     * Month T and the months before it, newest first.
     *
     * @param monthsCount  1..{@value com.hpms.constant.ReportConstants#AI_REPORT_MAX_MONTHS}
     * @param topDiseases  1..{@value com.hpms.constant.ReportConstants#AI_REPORT_MAX_TOP_DISEASES}
     */
    MonthlyMetricsReportResponse generateForEvaluationMonth(YearMonth evaluationMonth, int monthsCount, int topDiseases);
}
