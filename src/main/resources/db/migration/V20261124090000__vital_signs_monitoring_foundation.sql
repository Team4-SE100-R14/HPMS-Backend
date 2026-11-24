-- ==============================================================================
-- Migration V20261124090000: Vital sign recording and alerting foundation (UC-REC-05.*)
--   * vital_signs_record: AVPU becomes optional (the bedside sheet has six measured values, REQ-REC-01), a sheet
--     can be voided (never edited or deleted), the sheet code SH-YY-xxxx is unique
--   * vital_threshold_config / monitoring_setting: clinical thresholds and alerting policy kept in the database so
--     an administrator can change them without a release (REQ-REC-02, REQ-REC-04)
--   * indexes the alert engine and the unacknowledged-alert query rely on
-- ==============================================================================

-- ------------------------------------------------------------------------------
-- 1. vital_signs_record
-- ------------------------------------------------------------------------------

-- The nurse records six values; the AVPU level is not one of them, so it may stay empty
ALTER TABLE vital_signs_record ALTER COLUMN consciousness_level DROP NOT NULL;

-- A wrong sheet is voided with a reason and re-measured, never edited (REQ-REC-01 business rule 1)
ALTER TABLE vital_signs_record ADD COLUMN voided_at   TIMESTAMP WITH TIME ZONE;
ALTER TABLE vital_signs_record ADD COLUMN voided_by   VARCHAR(50);
ALTER TABLE vital_signs_record ADD COLUMN void_reason VARCHAR(255);

ALTER TABLE vital_signs_record ADD CONSTRAINT fk_vitals_voider
    FOREIGN KEY (voided_by) REFERENCES medical_staff(staff_id);
ALTER TABLE vital_signs_record ADD CONSTRAINT chk_vitals_void_all_or_none CHECK (
    (voided_at IS NULL AND voided_by IS NULL AND void_reason IS NULL)
    OR (voided_at IS NOT NULL AND voided_by IS NOT NULL AND void_reason IS NOT NULL));
ALTER TABLE vital_signs_record ADD CONSTRAINT chk_vitals_completeness CHECK (
    completeness_status IS NULL OR completeness_status IN ('COMPLETE', 'INCOMPLETE_VITAL_SIGNS'));

-- SH-YY-xxxx identifies a sheet; the unique index also makes a duplicate code a hard error
CREATE UNIQUE INDEX uq_vitals_code ON vital_signs_record(vitals_code) WHERE vitals_code IS NOT NULL;
-- latest valid sheets of an inpatient, newest first (charts, the "last measurement" of a bed card)
CREATE INDEX idx_vitals_inpatient_time ON vital_signs_record(inpatient_id, recorded_date_time DESC);

-- Append-only: a sheet can be inserted, and later only voided, once. Nothing else may change and no row is deleted.
CREATE OR REPLACE FUNCTION vital_signs_record_append_only() RETURNS trigger AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'vital_signs_record is append-only: a sheet cannot be deleted';
    END IF;
    IF OLD.voided_at IS NOT NULL THEN
        RAISE EXCEPTION 'vital_signs_record is append-only: a voided sheet cannot change';
    END IF;
    IF (to_jsonb(NEW) - 'voided_at' - 'voided_by' - 'void_reason')
           IS DISTINCT FROM (to_jsonb(OLD) - 'voided_at' - 'voided_by' - 'void_reason') THEN
        RAISE EXCEPTION 'vital_signs_record is append-only: only the void columns may change';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_vital_signs_record_append_only
    BEFORE UPDATE OR DELETE ON vital_signs_record
    FOR EACH ROW EXECUTE FUNCTION vital_signs_record_append_only();

-- ------------------------------------------------------------------------------
-- 2. Alert lookups
-- ------------------------------------------------------------------------------

-- cooldown fallback and "unacknowledged alerts of a ward" read alerts by inpatient and time
CREATE INDEX idx_alert_inpatient_detected ON medical_alert(inpatient_id, detected_time DESC);
CREATE INDEX idx_alert_dept_status        ON medical_alert(department_code, processing_status);
-- cooldown fallback: same parameter and level among the alerts of an inpatient
CREATE INDEX idx_alert_param_name_level   ON medical_alert_parameter(parameter_name, threshold_level);
CREATE UNIQUE INDEX uq_alert_code         ON medical_alert(alert_code) WHERE alert_code IS NOT NULL;

-- ------------------------------------------------------------------------------
-- 3. Threshold configuration (REQ-REC-02) and alerting policy (REQ-REC-04)
-- ------------------------------------------------------------------------------

-- One row per parameter. A value v is classified as:
--   RED    when v <= red_low_max or v >= red_high_min
--   YELLOW when v <= yellow_low_max or v >= yellow_high_min (and not RED)
--   NORMAL otherwise
-- A NULL bound is not used (SpO2 has no upper alert limit).
CREATE TABLE vital_threshold_config (
    parameter_name  VARCHAR(30)   PRIMARY KEY,
    red_low_max     NUMERIC(5, 1),
    yellow_low_max  NUMERIC(5, 1),
    yellow_high_min NUMERIC(5, 1),
    red_high_min    NUMERIC(5, 1),
    updated_at      TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_threshold_parameter CHECK (parameter_name IN
        ('RESPIRATORY_RATE', 'SPO2', 'PULSE_RATE', 'SYSTOLIC_BP', 'DIASTOLIC_BP', 'TEMPERATURE')),
    CONSTRAINT chk_threshold_order CHECK (
        (red_low_max IS NULL OR yellow_low_max IS NULL OR red_low_max < yellow_low_max)
        AND (yellow_low_max IS NULL OR yellow_high_min IS NULL OR yellow_low_max < yellow_high_min)
        AND (yellow_high_min IS NULL OR red_high_min IS NULL OR yellow_high_min < red_high_min))
);

-- Starting values of SRS REQ-REC-02 (ASM-04: samples, the hospital's medical board adjusts them)
INSERT INTO vital_threshold_config (parameter_name, red_low_max, yellow_low_max, yellow_high_min, red_high_min) VALUES
    ('RESPIRATORY_RATE',  8,    11,   21,    25),
    ('SPO2',              91,   93,   NULL,  NULL),
    ('PULSE_RATE',        40,   50,   101,   131),
    ('SYSTOLIC_BP',       90,   100,  141,   220),
    ('DIASTOLIC_BP',      49,   59,   90,    120),
    ('TEMPERATURE',       35.0, 36.0, 38.1,  39.1);

CREATE TABLE monitoring_setting (
    setting_key   VARCHAR(50) PRIMARY KEY,
    setting_value INT         NOT NULL,
    updated_at    TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_monitoring_setting_value CHECK (setting_value > 0)
);

INSERT INTO monitoring_setting (setting_key, setting_value) VALUES
    ('YELLOW_PARAMETER_COUNT', 2),
    ('ALERT_SUPPRESSION_MINUTES', 15);
