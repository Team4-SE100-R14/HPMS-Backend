package com.hpms.service.analytics;

import com.hpms.dto.response.analytics.MonthlyMetricsReportResponse;

import java.time.Instant;

/**
 * The payload sent to the n8n workflow of UC-REPORT-07. It carries the compiled, de-identified metrics so the workflow
 * does not have to fetch them again; the same data is also available from {@code GET /api/v1/analytics/monthly-data}.
 */
public record AiReportDispatch(
        String reportId,
        String reportMonth,
        String comparisonPeriod,
        Instant generatedAt,
        String triggerMode,
        MonthlyMetricsReportResponse metrics
) {
}
