-- ==============================================================================
-- Migration V20261205090000: report_export_log points at the user account (UC-REPORT-06)
-- ==============================================================================
--   An export is made by a signed-in user, and system_audit_log identifies the actor by user_account(user_id). An
--   export log that pointed at medical_staff could not record an administrator without a staff profile.
-- ==============================================================================

ALTER TABLE report_export_log DROP CONSTRAINT fk_report_export_user;
UPDATE report_export_log SET generated_by_user_id = NULL;
ALTER TABLE report_export_log ADD CONSTRAINT fk_report_export_user
    FOREIGN KEY (generated_by_user_id) REFERENCES user_account(user_id) ON DELETE SET NULL;

ALTER TABLE report_export_log ADD CONSTRAINT chk_report_export_status CHECK (status IN ('COMPLETED', 'FAILED'));
ALTER TABLE report_export_log ADD CONSTRAINT chk_report_export_format CHECK (output_format IN ('PDF', 'XLSX'));
