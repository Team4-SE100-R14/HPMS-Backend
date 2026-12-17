-- ==============================================================================
-- Migration V20261210090000: Result callback of the monthly AI report (UC-REPORT-07)
-- ==============================================================================

-- The AWS pipeline reports back the S3 key of the verified report (never a presigned
-- URL, which expires) and the Step Functions execution for support/reconciliation.
ALTER TABLE monthly_ai_report ADD COLUMN IF NOT EXISTS report_s3_key         VARCHAR(512);
ALTER TABLE monthly_ai_report ADD COLUMN IF NOT EXISTS pipeline_execution_arn VARCHAR(256);
