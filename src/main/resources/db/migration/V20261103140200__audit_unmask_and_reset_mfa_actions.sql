-- ==============================================================================
-- Migration V20261103140200: Audit Actions for PII Unmask and MFA Reset
-- ==============================================================================

ALTER TABLE system_audit_log DROP CONSTRAINT IF EXISTS chk_audit_log_action;
ALTER TABLE system_audit_log ADD CONSTRAINT chk_audit_log_action
    CHECK (action_type IN ('LOGIN', 'LOGOUT', 'VIEW', 'ADD', 'UPDATE', 'CANCEL', 'LOCK', 'AUTO_LOCK',
                           'DELETE', 'EXPORT', 'UNMASK', 'RESET_MFA'));
