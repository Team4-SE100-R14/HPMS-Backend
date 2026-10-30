-- ==============================================================================
-- Migration V20261030210007: Real-Time Telemetry & Emergency Alert Engine
-- ==============================================================================

-- Vital Signs Telemetry Record (Phiếu theo dõi sinh hiệu thời gian thực)
CREATE TABLE vital_signs_record (
    vitals_id           VARCHAR(50)   PRIMARY KEY,
    inpatient_id        VARCHAR(50),
    encounter_id        VARCHAR(50),
    measurement_context VARCHAR(30)   NOT NULL,
    recorded_date_time  TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    pulse_rate          INT,
    temperature         NUMERIC(4, 1),
    systolic_bp         INT,
    diastolic_bp        INT,
    respiratory_rate    INT,
    spo2                INT,
    consciousness_level VARCHAR(5)    NOT NULL,
    supplemental_oxygen BOOLEAN       NOT NULL DEFAULT FALSE,
    recorded_by         VARCHAR(50),
    completeness_status VARCHAR(30),
    vitals_code         VARCHAR(50),
    created_at          TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_vitals_inpatient FOREIGN KEY (inpatient_id) REFERENCES inpatient_record(inpatient_id) ON DELETE SET NULL,
    CONSTRAINT fk_vitals_encounter FOREIGN KEY (encounter_id) REFERENCES clinical_encounter(encounter_id) ON DELETE SET NULL,
    CONSTRAINT fk_vitals_recorder FOREIGN KEY (recorded_by) REFERENCES medical_staff(staff_id) ON DELETE SET NULL,
    CONSTRAINT chk_vitals_context CHECK (measurement_context IN ('TRIAGE', 'INPATIENT')),
    CONSTRAINT chk_vitals_pulse CHECK (pulse_rate IS NULL OR (pulse_rate >= 0 AND pulse_rate <= 300)),
    CONSTRAINT chk_vitals_temp CHECK (temperature IS NULL OR (temperature >= 30.0 AND temperature <= 45.0)),
    CONSTRAINT chk_vitals_sbp CHECK (systolic_bp IS NULL OR (systolic_bp >= 40 AND systolic_bp <= 300)),
    CONSTRAINT chk_vitals_dbp CHECK (diastolic_bp IS NULL OR (diastolic_bp >= 20 AND diastolic_bp <= 200)),
    CONSTRAINT chk_vitals_rr CHECK (respiratory_rate IS NULL OR (respiratory_rate >= 0 AND respiratory_rate <= 80)),
    CONSTRAINT chk_vitals_spo2 CHECK (spo2 IS NULL OR (spo2 >= 0 AND spo2 <= 100)),
    CONSTRAINT chk_vitals_avpu CHECK (consciousness_level IN ('A', 'V', 'P', 'U'))
);

-- Emergency Medical Alert Incident (Cảnh báo y tế khẩn cấp)
CREATE TABLE medical_alert (
    alert_id             VARCHAR(50)  PRIMARY KEY,
    vitals_id            VARCHAR(50)  NOT NULL,
    detected_time        TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    severity             VARCHAR(20)  NOT NULL,
    violating_parameters TEXT,
    patient_location     VARCHAR(255),
    notification_channel VARCHAR(50)  DEFAULT 'SSE',
    processing_status    VARCHAR(30)  NOT NULL DEFAULT 'TRIGGERED',
    handled_by_staff_id  VARCHAR(50),
    acknowledged_at      TIMESTAMP WITH TIME ZONE,
    inpatient_id         VARCHAR(50),
    department_code      VARCHAR(50),
    alert_code           VARCHAR(50),
    resolved_at          TIMESTAMP WITH TIME ZONE,
    created_at           TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at           TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_medical_alert_vitals FOREIGN KEY (vitals_id) REFERENCES vital_signs_record(vitals_id) ON DELETE CASCADE,
    CONSTRAINT fk_medical_alert_staff FOREIGN KEY (handled_by_staff_id) REFERENCES medical_staff(staff_id) ON DELETE SET NULL,
    CONSTRAINT fk_medical_alert_inpatient FOREIGN KEY (inpatient_id) REFERENCES inpatient_record(inpatient_id) ON DELETE SET NULL,
    CONSTRAINT fk_medical_alert_dept FOREIGN KEY (department_code) REFERENCES department(department_code) ON DELETE SET NULL,
    CONSTRAINT chk_medical_alert_severity CHECK (severity IN ('RED', 'ORANGE', 'YELLOW', 'BLUE', 'GREEN')),
    CONSTRAINT chk_medical_alert_status CHECK (processing_status IN ('TRIGGERED', 'ACKNOWLEDGED', 'RESOLVED'))
);

-- Emergency Alert Parameter Breach Snapshot (Thông số vi phạm ngưỡng cảnh báo)
CREATE TABLE medical_alert_parameter (
    alert_param_id  VARCHAR(50) PRIMARY KEY,
    alert_id        VARCHAR(50) NOT NULL,
    parameter_name  VARCHAR(50) NOT NULL,
    measured_value  VARCHAR(50) NOT NULL,
    threshold_level VARCHAR(20) NOT NULL,
    created_at      TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_alert_param_alert FOREIGN KEY (alert_id) REFERENCES medical_alert(alert_id) ON DELETE CASCADE,
    CONSTRAINT chk_alert_param_threshold CHECK (threshold_level IN ('RED', 'YELLOW', 'ORANGE'))
);

-- Indexes for Telemetry & Emergency Alerts
CREATE INDEX idx_vitals_inpatient  ON vital_signs_record(inpatient_id);
CREATE INDEX idx_vitals_encounter  ON vital_signs_record(encounter_id);
CREATE INDEX idx_vitals_recorded   ON vital_signs_record(recorded_date_time);
CREATE INDEX idx_alert_vitals      ON medical_alert(vitals_id);
CREATE INDEX idx_alert_severity    ON medical_alert(severity);
CREATE INDEX idx_alert_status      ON medical_alert(processing_status);
CREATE INDEX idx_alert_detected_at ON medical_alert(detected_time);
CREATE INDEX idx_alert_param_alert ON medical_alert_parameter(alert_id);
