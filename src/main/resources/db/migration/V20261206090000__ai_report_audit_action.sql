-- ==============================================================================
-- Migration V20261206090000: Audit action of the monthly AI report (UC-REPORT-07)
-- ==============================================================================

-- A manual or scheduled run of the monthly AI report is an auditable action.
ALTER TABLE system_audit_log DROP CONSTRAINT IF EXISTS chk_audit_log_action;
ALTER TABLE system_audit_log ADD CONSTRAINT chk_audit_log_action
    CHECK (action_type IN ('LOGIN', 'LOGOUT', 'VIEW', 'ADD', 'UPDATE', 'CANCEL', 'LOCK', 'AUTO_LOCK',
                           'DELETE', 'EXPORT', 'UNMASK', 'RESET_MFA', 'SYSTEM_WARNING', 'TRIGGER_AI_REPORT'));
