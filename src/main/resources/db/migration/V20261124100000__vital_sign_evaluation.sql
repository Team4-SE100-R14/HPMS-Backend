-- ==============================================================================
-- Migration V20261124100000: Evaluation of vital sign sheets (UC-REC-05.2.*, 05.4.*)
-- ==============================================================================

-- 1. The rule engine writes a warning when an evaluation is slow (REQ-REC-03: more than 200 ms) or fails.
ALTER TABLE system_audit_log DROP CONSTRAINT IF EXISTS chk_audit_log_action;
ALTER TABLE system_audit_log ADD CONSTRAINT chk_audit_log_action
    CHECK (action_type IN ('LOGIN', 'LOGOUT', 'VIEW', 'ADD', 'UPDATE', 'CANCEL', 'LOCK', 'AUTO_LOCK',
                           'DELETE', 'EXPORT', 'UNMASK', 'RESET_MFA', 'SYSTEM_WARNING'));

-- 2. The level of every parameter of every evaluated sheet (class diagram: KetQuaChiSo).
-- medical_alert_parameter only holds the parameters that breached, but the cooldown rules need to know the level of
-- the previous sheet (Yellow to Red bypasses the cooldown, a return to Normal resets it), and a trend chart needs
-- the levels of the whole history. A parameter that was not measured is MISSING: it is never read as normal.
CREATE TABLE vital_parameter_result (
    result_id       VARCHAR(50)  PRIMARY KEY,
    vitals_id       VARCHAR(50)  NOT NULL,
    inpatient_id    VARCHAR(50)  NOT NULL,
    parameter_name  VARCHAR(30)  NOT NULL,
    measured_value  NUMERIC(5, 1),
    threshold_level VARCHAR(10)  NOT NULL,
    measured_at     TIMESTAMP WITH TIME ZONE NOT NULL,
    evaluated_at    TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_result_vitals    FOREIGN KEY (vitals_id)    REFERENCES vital_signs_record(vitals_id),
    CONSTRAINT fk_result_inpatient FOREIGN KEY (inpatient_id) REFERENCES inpatient_record(inpatient_id),
    -- a sheet is evaluated once: a repeated event cannot store its levels twice
    CONSTRAINT uq_result_sheet_parameter UNIQUE (vitals_id, parameter_name),
    CONSTRAINT chk_result_parameter CHECK (parameter_name IN
        ('RESPIRATORY_RATE', 'SPO2', 'PULSE_RATE', 'SYSTOLIC_BP', 'DIASTOLIC_BP', 'TEMPERATURE')),
    CONSTRAINT chk_result_level CHECK (threshold_level IN ('NORMAL', 'YELLOW', 'RED', 'MISSING')),
    CONSTRAINT chk_result_missing CHECK ((threshold_level = 'MISSING') = (measured_value IS NULL))
);

CREATE INDEX idx_result_inpatient_parameter ON vital_parameter_result(inpatient_id, parameter_name, evaluated_at DESC);
