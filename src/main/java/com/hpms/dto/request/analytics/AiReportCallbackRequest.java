package com.hpms.dto.request.analytics;

import java.time.Instant;

/**
 * Result the AWS report pipeline posts back to the backend (UC-REPORT-07).
 *
 * @param reportId       the {@code monthly_ai_report} row; the path segment wins if both are present
 * @param reportMonth    {@code YYYY-MM} of the run, for cross-checking
 * @param status         {@code VERIFIED} or {@code FAILED}
 * @param attempts       Bedrock attempts used before the verifier accepted the draft
 * @param mismatchCount  numbers the deterministic verifier rejected in the last attempt
 * @param aiInsightSummary short executive summary shown in the list view
 * @param aiInsightFull  full structured report (JSON text)
 * @param reportS3Key    S3 key of the verified report; never a presigned URL, which expires
 * @param executionArn   Step Functions execution ARN
 * @param generatedAt    when the pipeline finished
 */
public record AiReportCallbackRequest(
        String reportId,
        String reportMonth,
        String status,
        Integer attempts,
        Integer mismatchCount,
        String aiInsightSummary,
        String aiInsightFull,
        String reportS3Key,
        String executionArn,
        Instant generatedAt
) {
}
