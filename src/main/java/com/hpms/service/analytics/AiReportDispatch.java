package com.hpms.service.analytics;

import com.hpms.dto.response.analytics.MonthlyMetricsReportResponse;

import java.time.Instant;
import java.util.List;

/**
 * The payload sent to the AI reporting workflow of UC-REPORT-07. It carries the compiled, de-identified metrics,
 * the requested multi-month window, an optional baseline comparison period (for YoY/QoQ), and active Email/Telegram recipients.
 */
public record AiReportDispatch(
        String reportId,
        String reportMonth,
        String comparisonPeriod,
        Instant generatedAt,
        String triggerMode,
        MonthlyMetricsReportResponse metrics,
        int monthsCount,
        String compareMonth,
        Integer compareMonthsCount,
        List<String> recipientEmails,
        List<String> telegramChatIds
) {
    public AiReportDispatch(
            String reportId,
            String reportMonth,
            String comparisonPeriod,
            Instant generatedAt,
            String triggerMode,
            MonthlyMetricsReportResponse metrics) {
        this(
                reportId,
                reportMonth,
                comparisonPeriod,
                generatedAt,
                triggerMode,
                metrics,
                metrics != null && metrics.months() != null && !metrics.months().isEmpty()
                        ? metrics.months().size() : 1,
                null,
                null,
                List.of(),
                List.of()
        );
    }

    public AiReportDispatch(
            String reportId,
            String reportMonth,
            String comparisonPeriod,
            Instant generatedAt,
            String triggerMode,
            MonthlyMetricsReportResponse metrics,
            int monthsCount,
            List<String> recipientEmails,
            List<String> telegramChatIds) {
        this(reportId, reportMonth, comparisonPeriod, generatedAt, triggerMode, metrics,
                monthsCount, null, null, recipientEmails, telegramChatIds);
    }
}
