-- ==============================================================================
-- HPMS (Hospital & Patient Management System) - Database Migration
-- Flyway Script: V1__init_hpms_schema.sql
-- Target Database: PostgreSQL 16.1
-- Description: Initializes core domain entity tables aligned with the HPMS ERD.
--              All identifiers are in English.
--              Enums are enforced via CHECK constraints (no PostgreSQL ENUM types).
--              All FK relationships use explicit CONSTRAINT ... FOREIGN KEY syntax.
-- ==============================================================================

-- ------------------------------------------------------------------------------
-- 1. Personnel & Patient Group
-- ------------------------------------------------------------------------------

-- Medical Personnel / System Users
CREATE TABLE medical_staff (
    staff_id            VARCHAR(20)  PRIMARY KEY,
    full_name           VARCHAR(100) NOT NULL,
    date_of_birth       DATE         NOT NULL,
    gender              VARCHAR(10)  NOT NULL,
    citizen_id          VARCHAR(12)  UNIQUE,
    phone_number        VARCHAR(15)  NOT NULL,
    address             VARCHAR(255) NOT NULL,
    role                VARCHAR(30)  NOT NULL,
    department          VARCHAR(100),
    practice_certificate VARCHAR(50),
    is_active           BOOLEAN      NOT NULL DEFAULT TRUE,
    username            VARCHAR(50)  NOT NULL UNIQUE,
    password_hash       VARCHAR(255) NOT NULL,
    mfa_enabled         BOOLEAN      NOT NULL DEFAULT TRUE,
    mfa_enrolled        BOOLEAN      NOT NULL DEFAULT FALSE,
    mfa_secret_encrypted VARCHAR(255),
    backup_codes_hash   TEXT ARRAY DEFAULT ARRAY[],
    backup_codes_remaining INT NOT NULL DEFAULT 0,
    created_at          TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at          TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_medical_staff_gender CHECK (gender IN ('MALE', 'FEMALE', 'OTHER')),
    CONSTRAINT chk_medical_staff_role   CHECK (role   IN ('NURSE', 'DOCTOR', 'PARACLINICAL_TECHNICIAN', 'ADMIN')),
    CONSTRAINT chk_medical_staff_backup_codes CHECK (backup_codes_remaining >= 0 AND backup_codes_remaining <= 8)
);

-- Patient Entity
CREATE TABLE patient (
    patient_id              VARCHAR(20)  PRIMARY KEY,
    full_name               VARCHAR(100) NOT NULL,
    date_of_birth           DATE         NOT NULL,
    gender                  VARCHAR(10)  NOT NULL,
    citizen_id              VARCHAR(12)  UNIQUE,
    phone_number            VARCHAR(15)  NOT NULL,
    address                 VARCHAR(255) NOT NULL,
    health_insurance_number VARCHAR(20)  UNIQUE,
    emergency_contact_name  VARCHAR(100) NOT NULL,
    emergency_contact_phone VARCHAR(15)  NOT NULL,
    registration_date       DATE         NOT NULL DEFAULT CURRENT_DATE,
    created_at              TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at              TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_patient_gender CHECK (gender IN ('MALE', 'FEMALE', 'OTHER'))
);

-- Lifelong Health Record (one-to-one with patient)
CREATE TABLE health_record (
    record_id    VARCHAR(20) PRIMARY KEY,
    patient_id   VARCHAR(20) NOT NULL UNIQUE,
    created_date DATE        NOT NULL DEFAULT CURRENT_DATE,
    status       VARCHAR(30) NOT NULL DEFAULT 'ACTIVE',
    created_at   TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at   TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_health_record_patient FOREIGN KEY (patient_id) REFERENCES patient(patient_id) ON DELETE RESTRICT,
    CONSTRAINT chk_health_record_status CHECK (status IN ('ACTIVE', 'LOCKED'))
);

-- Medical Disease History (linked to health record)
CREATE TABLE medical_history (
    history_id       VARCHAR(20)  PRIMARY KEY,
    record_id        VARCHAR(20)  NOT NULL,
    condition_name   VARCHAR(255) NOT NULL,
    diagnosis_date   DATE         NOT NULL,
    description      TEXT,
    status           VARCHAR(30)  NOT NULL,
    created_at       TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at       TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_medical_history_record FOREIGN KEY (record_id) REFERENCES health_record(record_id) ON DELETE CASCADE,
    CONSTRAINT chk_medical_history_status CHECK (status IN ('ONGOING', 'PAST', 'TREATED')),
    CONSTRAINT chk_medical_history_date   CHECK (diagnosis_date <= CURRENT_DATE)
);

-- Drug Allergy History
CREATE TABLE drug_allergy_history (
    allergy_id              VARCHAR(20)  PRIMARY KEY,
    patient_id              VARCHAR(20)  NOT NULL,
    active_ingredient       VARCHAR(255) NOT NULL,
    severity                VARCHAR(30)  NOT NULL,
    clinical_manifestation  TEXT,
    recorded_date           DATE         NOT NULL DEFAULT CURRENT_DATE,
    created_at              TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at              TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_drug_allergy_patient FOREIGN KEY (patient_id) REFERENCES patient(patient_id) ON DELETE CASCADE,
    CONSTRAINT chk_drug_allergy_severity CHECK (severity IN ('MILD', 'MODERATE', 'ANAPHYLAXIS')),
    CONSTRAINT chk_drug_allergy_date     CHECK (recorded_date <= CURRENT_DATE)
);

-- ------------------------------------------------------------------------------
-- 2. Outpatient & Paraclinical Group
-- ------------------------------------------------------------------------------

-- Clinical Outpatient Examination
CREATE TABLE clinical_encounter (
    encounter_id          VARCHAR(20) PRIMARY KEY,
    patient_id            VARCHAR(20) NOT NULL,
    record_id             VARCHAR(20) NOT NULL,
    doctor_id             VARCHAR(20) NOT NULL,
    exam_date_time        TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    chief_complaint       TEXT        NOT NULL,
    clinical_symptoms     TEXT,
    preliminary_icd10_code VARCHAR(20),
    final_icd10_code      VARCHAR(20),
    treatment_conclusion  TEXT,
    acuity_category       VARCHAR(20),
    priority_level        INT,
    queue_number          INT,
    status                VARCHAR(30) NOT NULL DEFAULT 'WAITING',
    is_locked             BOOLEAN     NOT NULL DEFAULT FALSE,
    closure_note          VARCHAR(255),
    created_at            TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    completion_time       TIMESTAMP WITH TIME ZONE,
    locked_at             TIMESTAMP WITH TIME ZONE,
    locked_by             VARCHAR(20),
    CONSTRAINT fk_clinical_encounter_patient  FOREIGN KEY (patient_id) REFERENCES patient(patient_id)      ON DELETE RESTRICT,
    CONSTRAINT fk_clinical_encounter_record   FOREIGN KEY (record_id)  REFERENCES health_record(record_id)  ON DELETE RESTRICT,
    CONSTRAINT fk_clinical_encounter_doctor   FOREIGN KEY (doctor_id)  REFERENCES medical_staff(staff_id)   ON DELETE RESTRICT,
    CONSTRAINT fk_clinical_encounter_locked_by FOREIGN KEY (locked_by) REFERENCES medical_staff(staff_id)   ON DELETE SET NULL,
    CONSTRAINT chk_clinical_encounter_acuity  CHECK (acuity_category IS NULL OR acuity_category IN ('EMERGENCY', 'NON_EMERGENCY')),
    CONSTRAINT chk_clinical_encounter_priority CHECK (priority_level IS NULL OR (priority_level >= 1 AND priority_level <= 5)),
    CONSTRAINT chk_clinical_encounter_status  CHECK (status IN ('WAITING', 'IN_PROGRESS', 'AWAITING_LAB', 'COMPLETED'))
);

-- Paraclinical Diagnostic Order
CREATE TABLE paraclinical_order (
    order_id              VARCHAR(20) PRIMARY KEY,
    encounter_id          VARCHAR(20) NOT NULL UNIQUE,
    order_date_time       TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    provisional_diagnosis VARCHAR(500),
    overall_status        VARCHAR(30) NOT NULL DEFAULT 'PENDING',
    ordered_by            VARCHAR(20) NOT NULL,
    created_at            TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at            TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_paraclinical_order_encounter FOREIGN KEY (encounter_id) REFERENCES clinical_encounter(encounter_id) ON DELETE RESTRICT,
    CONSTRAINT fk_paraclinical_order_staff     FOREIGN KEY (ordered_by)   REFERENCES medical_staff(staff_id)         ON DELETE RESTRICT,
    CONSTRAINT chk_paraclinical_order_status   CHECK (overall_status IN ('PENDING', 'PROCESSING', 'COMPLETED'))
);

-- Paraclinical Order Detail / Result
CREATE TABLE paraclinical_order_detail (
    detail_id              VARCHAR(20) PRIMARY KEY,
    order_id               VARCHAR(20) NOT NULL,
    service_code           VARCHAR(50) NOT NULL,
    service_type           VARCHAR(50) NOT NULL,
    quantitative_result    VARCHAR(255),
    qualitative_conclusion TEXT,
    image_path             VARCHAR(500),
    detail_status          VARCHAR(30) NOT NULL DEFAULT 'PENDING',
    completed_time         TIMESTAMP WITH TIME ZONE,
    technician_id          VARCHAR(20),
    created_at             TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at             TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_paraclinical_detail_order     FOREIGN KEY (order_id)     REFERENCES paraclinical_order(order_id)   ON DELETE CASCADE,
    CONSTRAINT fk_paraclinical_detail_technician FOREIGN KEY (technician_id) REFERENCES medical_staff(staff_id)      ON DELETE SET NULL,
    CONSTRAINT chk_paraclinical_service_type    CHECK (service_type  IN ('LABORATORY', 'IMAGING')),
    CONSTRAINT chk_paraclinical_detail_status   CHECK (detail_status IN ('PENDING', 'PROCESSING', 'COMPLETED'))
);

-- ------------------------------------------------------------------------------
-- 3. Pharmacy & Medication Safety Group
-- ------------------------------------------------------------------------------

-- Medication Catalog
CREATE TABLE medication (
    medication_id        VARCHAR(20)  PRIMARY KEY,
    medication_code      VARCHAR(20)  UNIQUE,
    commercial_name      VARCHAR(255) NOT NULL,
    active_ingredient    VARCHAR(255) NOT NULL,
    dosage_strength      VARCHAR(100) NOT NULL,
    dosage_form          VARCHAR(100),
    unit_of_measure      VARCHAR(50)  NOT NULL,
    administration_route VARCHAR(50)  NOT NULL,
    created_at           TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at           TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- Electronic Prescription
CREATE TABLE prescription (
    prescription_id        VARCHAR(20) PRIMARY KEY,
    encounter_id           VARCHAR(20) NOT NULL,
    doctor_id              VARCHAR(20) NOT NULL,
    prescribed_date_time   TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    doctor_instructions    VARCHAR(500),
    status                 VARCHAR(30) NOT NULL DEFAULT 'DRAFT',
    parent_prescription_id VARCHAR(20),
    replacement_reason     TEXT,
    created_at             TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at             TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_prescription_encounter FOREIGN KEY (encounter_id)           REFERENCES clinical_encounter(encounter_id) ON DELETE RESTRICT,
    CONSTRAINT fk_prescription_doctor   FOREIGN KEY (doctor_id)               REFERENCES medical_staff(staff_id)          ON DELETE RESTRICT,
    CONSTRAINT fk_prescription_parent   FOREIGN KEY (parent_prescription_id)  REFERENCES prescription(prescription_id)    ON DELETE SET NULL,
    CONSTRAINT chk_prescription_status  CHECK (status IN ('DRAFT', 'LOCKED', 'CANCELLED'))
);

-- Prescription Detail Line
CREATE TABLE prescription_detail (
    detail_id               BIGSERIAL   PRIMARY KEY,
    prescription_id         VARCHAR(20) NOT NULL,
    medication_id           VARCHAR(20) NOT NULL,
    quantity                INT         NOT NULL,
    dosage_instructions     VARCHAR(255),
    administration_route    VARCHAR(50),
    usage_frequency         VARCHAR(100),
    duration_days           INT         NOT NULL,
    clinical_justification  TEXT,
    CONSTRAINT fk_prescription_detail_prescription FOREIGN KEY (prescription_id) REFERENCES prescription(prescription_id) ON DELETE CASCADE,
    CONSTRAINT fk_prescription_detail_medication   FOREIGN KEY (medication_id)   REFERENCES medication(medication_id)     ON DELETE RESTRICT,
    CONSTRAINT chk_prescription_detail_quantity CHECK (quantity > 0),
    CONSTRAINT chk_prescription_detail_duration CHECK (duration_days >= 1)
);

-- Medication Safety Check Result (Allergy & DDI Snapshot)
CREATE TABLE medication_safety_check (
    check_id               VARCHAR(20) PRIMARY KEY,
    prescription_id        VARCHAR(20) NOT NULL,
    doctor_id              VARCHAR(20) NOT NULL,
    evaluation_date_time   TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    allergy_check_result   VARCHAR(50),
    allergy_severity       VARCHAR(50),
    ddi_check_result       VARCHAR(50),
    ddi_severity           VARCHAR(50),
    warning_list_json      JSONB DEFAULT '[]'::jsonb,
    system_decision        VARCHAR(30) NOT NULL,
    clinical_rationale     TEXT,
    created_at             TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_safety_check_prescription FOREIGN KEY (prescription_id) REFERENCES prescription(prescription_id)  ON DELETE CASCADE,
    CONSTRAINT fk_safety_check_doctor       FOREIGN KEY (doctor_id)       REFERENCES medical_staff(staff_id)        ON DELETE RESTRICT,
    CONSTRAINT chk_safety_check_decision    CHECK (system_decision IN ('ALLOW', 'WARNING', 'BLOCK'))
);

-- ------------------------------------------------------------------------------
-- 4. Inpatient Treatment & Bed Management Group
-- ------------------------------------------------------------------------------

-- Inpatient Medical Record
CREATE TABLE inpatient_record (
    inpatient_id           VARCHAR(20)  PRIMARY KEY,
    record_id              VARCHAR(20)  NOT NULL,
    admission_date_time    TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    discharge_date_time    TIMESTAMP WITH TIME ZONE,
    admitting_department   VARCHAR(100) NOT NULL,
    admission_diagnosis    VARCHAR(255) NOT NULL,
    status                 VARCHAR(30)  NOT NULL DEFAULT 'INITIALIZED',
    attending_doctor_id    VARCHAR(20)  NOT NULL,
    created_at             TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at             TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_inpatient_record_health_record FOREIGN KEY (record_id)           REFERENCES health_record(record_id)   ON DELETE RESTRICT,
    CONSTRAINT fk_inpatient_record_doctor        FOREIGN KEY (attending_doctor_id) REFERENCES medical_staff(staff_id)    ON DELETE RESTRICT,
    CONSTRAINT chk_inpatient_status              CHECK (status IN ('INITIALIZED', 'UNDER_TREATMENT', 'DISCHARGED')),
    CONSTRAINT chk_inpatient_discharge_time      CHECK (discharge_date_time IS NULL OR discharge_date_time >= admission_date_time)
);

-- Hospital Bed Master
CREATE TABLE bed (
    bed_id      VARCHAR(20)  PRIMARY KEY,
    room_number VARCHAR(50)  NOT NULL,
    department  VARCHAR(100) NOT NULL,
    bed_status  VARCHAR(30)  NOT NULL DEFAULT 'AVAILABLE',
    created_at  TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at  TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_bed_status CHECK (bed_status IN ('AVAILABLE', 'OCCUPIED', 'PENDING_DISINFECTION', 'MAINTENANCE'))
);

-- Bed Allocation & Transfer History
CREATE TABLE bed_usage_history (
    history_id     VARCHAR(20) PRIMARY KEY,
    inpatient_id   VARCHAR(20) NOT NULL,
    bed_id         VARCHAR(20) NOT NULL,
    start_time     TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    end_time       TIMESTAMP WITH TIME ZONE,
    release_reason VARCHAR(50),
    created_at     TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_bed_usage_inpatient FOREIGN KEY (inpatient_id) REFERENCES inpatient_record(inpatient_id) ON DELETE CASCADE,
    CONSTRAINT fk_bed_usage_bed       FOREIGN KEY (bed_id)       REFERENCES bed(bed_id)                    ON DELETE RESTRICT,
    CONSTRAINT chk_bed_usage_reason   CHECK (release_reason IS NULL OR release_reason IN ('DISCHARGE', 'DEPARTMENT_TRANSFER', 'BED_TRANSFER')),
    CONSTRAINT chk_bed_usage_duration CHECK (end_time IS NULL OR end_time >= start_time)
);

-- ------------------------------------------------------------------------------
-- 5. Real-Time Vital Signs & Emergency Alert Group
-- ------------------------------------------------------------------------------

-- Vital Signs Telemetry Record
CREATE TABLE vital_signs_record (
    vitals_id            VARCHAR(20) PRIMARY KEY,
    inpatient_id         VARCHAR(20),
    encounter_id         VARCHAR(20),
    measurement_context  VARCHAR(30) NOT NULL,
    recorded_date_time   TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    pulse_rate           INT,
    temperature          NUMERIC(4,1),
    systolic_bp          INT,
    diastolic_bp         INT,
    respiratory_rate     INT,
    spo2                 NUMERIC(4,1),
    consciousness_level  VARCHAR(5)  NOT NULL,
    supplemental_oxygen  BOOLEAN     NOT NULL DEFAULT FALSE,
    created_at           TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_vitals_inpatient FOREIGN KEY (inpatient_id) REFERENCES inpatient_record(inpatient_id) ON DELETE SET NULL,
    CONSTRAINT fk_vitals_encounter FOREIGN KEY (encounter_id) REFERENCES clinical_encounter(encounter_id) ON DELETE SET NULL,
    CONSTRAINT chk_vitals_context      CHECK (measurement_context IN ('TRIAGE', 'INPATIENT')),
    CONSTRAINT chk_vitals_pulse        CHECK (pulse_rate IS NULL OR (pulse_rate >= 0 AND pulse_rate <= 300)),
    CONSTRAINT chk_vitals_temp         CHECK (temperature IS NULL OR (temperature >= 30.0 AND temperature <= 45.0)),
    CONSTRAINT chk_vitals_sbp          CHECK (systolic_bp IS NULL OR (systolic_bp >= 40 AND systolic_bp <= 300)),
    CONSTRAINT chk_vitals_dbp          CHECK (diastolic_bp IS NULL OR (diastolic_bp >= 20 AND diastolic_bp <= 200)),
    CONSTRAINT chk_vitals_rr           CHECK (respiratory_rate IS NULL OR (respiratory_rate >= 0 AND respiratory_rate <= 80)),
    CONSTRAINT chk_vitals_spo2         CHECK (spo2 IS NULL OR (spo2 >= 0.0 AND spo2 <= 100.0)),
    CONSTRAINT chk_vitals_avpu         CHECK (consciousness_level IN ('A', 'V', 'P', 'U'))
);

-- Emergency Medical Alert
CREATE TABLE medical_alert (
    alert_id               VARCHAR(20)  PRIMARY KEY,
    vitals_id              VARCHAR(20)  NOT NULL,
    detected_time          TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    severity               VARCHAR(20)  NOT NULL,
    violating_parameters   TEXT,
    patient_location       VARCHAR(255),
    notification_channel   VARCHAR(50)  DEFAULT 'SSE',
    processing_status      VARCHAR(30)  NOT NULL DEFAULT 'TRIGGERED',
    response_time          TIMESTAMP WITH TIME ZONE,
    handled_by_staff_id    VARCHAR(20),
    created_at             TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at             TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_medical_alert_vitals FOREIGN KEY (vitals_id)           REFERENCES vital_signs_record(vitals_id) ON DELETE CASCADE,
    CONSTRAINT fk_medical_alert_staff  FOREIGN KEY (handled_by_staff_id) REFERENCES medical_staff(staff_id)       ON DELETE SET NULL,
    CONSTRAINT chk_medical_alert_severity CHECK (severity          IN ('RED', 'ORANGE', 'YELLOW', 'BLUE', 'GREEN')),
    CONSTRAINT chk_medical_alert_status  CHECK (processing_status IN ('TRIGGERED', 'ACKNOWLEDGED', 'RESOLVED'))
);

-- ------------------------------------------------------------------------------
-- 6. Append-Only System Audit Log Group
-- ------------------------------------------------------------------------------

-- System Audit Log
CREATE TABLE system_audit_log (
    log_id           BIGSERIAL   PRIMARY KEY,
    actor_id         VARCHAR(20),
    action_timestamp TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    action_type      VARCHAR(50)  NOT NULL,
    data_entity      VARCHAR(100) NOT NULL,
    target_id        VARCHAR(50),
    outcome          VARCHAR(20)  NOT NULL,
    change_diff      JSONB,
    created_at       TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_audit_log_actor       FOREIGN KEY (actor_id)   REFERENCES medical_staff(staff_id) ON DELETE SET NULL,
    CONSTRAINT chk_audit_log_action     CHECK (action_type IN ('LOGIN', 'LOGOUT', 'VIEW', 'ADD', 'UPDATE', 'CANCEL', 'LOCK', 'AUTO_LOCK', 'DELETE', 'EXPORT')),
    CONSTRAINT chk_audit_log_outcome    CHECK (outcome     IN ('SUCCESS', 'FAILURE'))
);

-- ==============================================================================
-- High-Performance Indexing Strategy
-- ==============================================================================

-- Medical Staff & Patient Lookups
CREATE INDEX idx_medical_staff_username   ON medical_staff(username);
CREATE INDEX idx_medical_staff_role       ON medical_staff(role);
CREATE INDEX idx_medical_staff_citizen_id ON medical_staff(citizen_id);
CREATE INDEX idx_patient_phone_number     ON patient(phone_number);
CREATE INDEX idx_patient_citizen_id       ON patient(citizen_id);
CREATE INDEX idx_patient_insurance        ON patient(health_insurance_number);

-- Health Record & Histories
CREATE INDEX idx_health_record_patient_id        ON health_record(patient_id);
CREATE INDEX idx_medical_history_record_id       ON medical_history(record_id);
CREATE INDEX idx_drug_allergy_history_patient_id ON drug_allergy_history(patient_id);

-- Clinical Encounters
CREATE INDEX idx_clinical_encounter_patient_id ON clinical_encounter(patient_id);
CREATE INDEX idx_clinical_encounter_record_id  ON clinical_encounter(record_id);
CREATE INDEX idx_clinical_encounter_doctor_id  ON clinical_encounter(doctor_id);
CREATE INDEX idx_clinical_encounter_time       ON clinical_encounter(exam_date_time);
CREATE INDEX idx_clinical_encounter_status     ON clinical_encounter(status);
CREATE INDEX idx_clinical_encounter_is_locked  ON clinical_encounter(is_locked);

-- Paraclinical Diagnostics
CREATE INDEX idx_paraclinical_order_encounter_id ON paraclinical_order(encounter_id);
CREATE INDEX idx_paraclinical_order_status       ON paraclinical_order(overall_status);
CREATE INDEX idx_paraclinical_detail_order_id    ON paraclinical_order_detail(order_id);
CREATE INDEX idx_paraclinical_detail_status      ON paraclinical_order_detail(detail_status);

-- Medications & Prescriptions
CREATE INDEX idx_medication_commercial_name    ON medication(commercial_name);
CREATE INDEX idx_medication_active_ingredient  ON medication(active_ingredient);
CREATE INDEX idx_medication_code               ON medication(medication_code);
CREATE INDEX idx_prescription_encounter_id     ON prescription(encounter_id);
CREATE INDEX idx_prescription_doctor_id        ON prescription(doctor_id);
CREATE INDEX idx_prescription_status           ON prescription(status);
CREATE INDEX idx_prescription_detail_presc_id  ON prescription_detail(prescription_id);
CREATE INDEX idx_prescription_detail_med_id    ON prescription_detail(medication_id);
CREATE INDEX idx_med_safety_check_presc_id     ON medication_safety_check(prescription_id);

-- Inpatient Treatment & Bed Tracking
CREATE INDEX idx_inpatient_record_record_id    ON inpatient_record(record_id);
CREATE INDEX idx_inpatient_record_doctor_id    ON inpatient_record(attending_doctor_id);
CREATE INDEX idx_inpatient_record_status       ON inpatient_record(status);
CREATE INDEX idx_bed_department                ON bed(department);
CREATE INDEX idx_bed_status                    ON bed(bed_status);
CREATE INDEX idx_bed_usage_inpatient_id        ON bed_usage_history(inpatient_id);
CREATE INDEX idx_bed_usage_bed_id              ON bed_usage_history(bed_id);

-- Vitals & Emergency Alerts
CREATE INDEX idx_vitals_inpatient_id   ON vital_signs_record(inpatient_id);
CREATE INDEX idx_vitals_encounter_id   ON vital_signs_record(encounter_id);
CREATE INDEX idx_vitals_recorded_at    ON vital_signs_record(recorded_date_time);
CREATE INDEX idx_medical_alert_vitals  ON medical_alert(vitals_id);
CREATE INDEX idx_medical_alert_severity ON medical_alert(severity);
CREATE INDEX idx_medical_alert_status  ON medical_alert(processing_status);
CREATE INDEX idx_medical_alert_time    ON medical_alert(detected_time);

-- System Audit Log
CREATE INDEX idx_audit_log_timestamp   ON system_audit_log(action_timestamp);
CREATE INDEX idx_audit_log_actor_id    ON system_audit_log(actor_id);
CREATE INDEX idx_audit_log_action_type ON system_audit_log(action_type);
CREATE INDEX idx_audit_log_entity      ON system_audit_log(data_entity, target_id);
