package com.hpms.dto.response.analytics;

import java.time.Instant;

/**
 * The record of a manual AI report run (UC-REPORT-07).
 *
 * @param reportId          id of the {@code monthly_ai_report} row
 * @param reportMonth       the evaluation month {@code YYYY-MM}
 * @param comparisonPeriod  the months the report compared
 * @param generatedAt       when the run was recorded
 * @param triggerMode       {@code MANUAL} or {@code SCHEDULED}
 * @param factCheckStatus   {@code PENDING} while the workflow runs, {@code AI_UNAVAILABLE} when it could not be called
 * @param webhookDispatched whether the n8n webhook accepted the run
 * @param cooldownUntil     the manual trigger is refused until this instant
 * @param message           a message for the administrator, including the SRS fallback notice
 * @param disclaimer        the immutable non-liability notice the briefing must display
 */
public record AiReportTriggerResponse(
        String reportId,
        String reportMonth,
        String comparisonPeriod,
        Instant generatedAt,
        String triggerMode,
        String factCheckStatus,
        boolean webhookDispatched,
        Instant cooldownUntil,
        String message,
        String disclaimer
) {
}
