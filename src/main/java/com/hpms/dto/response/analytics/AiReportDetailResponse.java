package com.hpms.dto.response.analytics;

import java.time.Instant;

/**
 * One recorded monthly AI report, as the administrator console reads it.
 *
 * @param reportId          id of the {@code monthly_ai_report} row
 * @param reportMonth       {@code YYYY-MM}
 * @param comparisonPeriod  the months the run compared
 * @param factCheckStatus   {@code PENDING}, {@code VERIFIED}, {@code FAILED} or {@code AI_UNAVAILABLE}
 * @param aiInsightSummary  short executive summary (null while the pipeline runs)
 * @param aiInsightFull     full narrative as JSON text (null while the pipeline runs)
 * @param reportS3Key       S3 key of the verified report; the presigned URL is generated on demand
 * @param pipelineExecutionArn Step Functions execution that produced the run
 * @param generatedAt       when the run was recorded
 * @param emailDispatchedAt when the email branch delivered the report
 * @param zaloDispatchedAt  when the chat branch delivered the report
 * @param downloadable      whether {@code /download} can issue a presigned URL for this run
 */
public record AiReportDetailResponse(
        String reportId,
        String reportMonth,
        String comparisonPeriod,
        String factCheckStatus,
        String aiInsightSummary,
        String aiInsightFull,
        String reportS3Key,
        String pipelineExecutionArn,
        Instant generatedAt,
        Instant emailDispatchedAt,
        Instant zaloDispatchedAt,
        boolean downloadable
) {
}
