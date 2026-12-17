package com.hpms.dto.response.analytics;

import java.time.Instant;
import java.util.List;

/**
 * The de-identified payload the monthly AI workflow reads (UC-REPORT-07):
 * the evaluation month T and the two months before it, newest first.
 *
 * @param evaluationMonth  {@code YYYY-MM} of month T
 * @param comparisonPeriod the range covered, for example {@code 2026-08..2026-10}
 * @param generatedAt      when the metrics were compiled
 * @param months           one entry per month, newest first
 */
public record MonthlyMetricsReportResponse(
        String evaluationMonth,
        String comparisonPeriod,
        Instant generatedAt,
        List<MonthlyMetricsResponse> months
) {
}
