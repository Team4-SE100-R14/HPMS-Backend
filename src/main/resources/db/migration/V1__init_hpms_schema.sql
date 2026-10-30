-- ==============================================================================
-- HPMS (Hospital & Patient Management System) - Database Migration
-- Flyway Script: V1__init_hpms_schema.sql
-- Target Database: PostgreSQL 16.1
-- Description: Initializes 22 core domain entity tables in English with explicit
--              CHECK constraints for enums and FOREIGN KEY constraints for relationships.
-- ==============================================================================

-- ------------------------------------------------------------------------------
-- 1. Patient & Personnel Group
-- ------------------------------------------------------------------------------

-- Base Person Entity (Abstract Person demographic attributes)
CREATE TABLE person (
    id VARCHAR(50) PRIMARY KEY,
    full_name VARCHAR(100) NOT NULL,
    date_of_birth DATE NOT NULL,
    gender VARCHAR(10) NOT NULL,
    citizen_id VARCHAR(12) UNIQUE,
    phone_number VARCHAR(15) NOT NULL,
    address VARCHAR(255) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_person_gender CHECK (gender IN ('Male', 'Female', 'Other')),
    CONSTRAINT chk_person_dob CHECK (date_of_birth < CURRENT_DATE)
);

-- Medical Personnel / System Users
CREATE TABLE medical_staff (
    staff_id VARCHAR(20) PRIMARY KEY,
    person_id VARCHAR(50) NOT NULL UNIQUE,
    role VARCHAR(30) NOT NULL,
    departments TEXT ARRAY NOT NULL DEFAULT ARRAY[],
    practice_certificate VARCHAR(50),
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    username VARCHAR(50) NOT NULL UNIQUE,
    password_hash VARCHAR(255) NOT NULL,
    mfa_enabled BOOLEAN NOT NULL DEFAULT TRUE,
    mfa_enrolled BOOLEAN NOT NULL DEFAULT FALSE,
    mfa_secret_encrypted VARCHAR(255),
    backup_codes_hash TEXT ARRAY DEFAULT ARRAY[],
    backup_codes_remaining INT NOT NULL DEFAULT 0,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_medical_staff_person FOREIGN KEY (person_id) REFERENCES person(id) ON DELETE RESTRICT,
    CONSTRAINT chk_medical_staff_role CHECK (role IN ('ADMIN', 'RECEPTIONIST', 'DOCTOR', 'NURSE', 'LAB_TECHNICIAN')),
    CONSTRAINT chk_medical_staff_backup_codes CHECK (backup_codes_remaining >= 0 AND backup_codes_remaining <= 8)
);

-- Patient Entity
CREATE TABLE patient (
    patient_id VARCHAR(20) PRIMARY KEY,
    person_id VARCHAR(50) NOT NULL UNIQUE,
    insurance_number VARCHAR(20) UNIQUE,
    blood_type VARCHAR(5),
    emergency_contact_name VARCHAR(100) NOT NULL,
    emergency_contact_phone VARCHAR(15) NOT NULL,
    registration_date DATE NOT NULL DEFAULT CURRENT_DATE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_patient_person FOREIGN KEY (person_id) REFERENCES person(id) ON DELETE RESTRICT,
    CONSTRAINT chk_patient_blood_type CHECK (blood_type IN ('A+', 'A-', 'B+', 'B-', 'AB+', 'AB-', 'O+', 'O-'))
);

-- Lifelong Health Record
CREATE TABLE health_record (
    record_id VARCHAR(20) PRIMARY KEY,
    patient_id VARCHAR(20) NOT NULL UNIQUE,
    created_date DATE NOT NULL DEFAULT CURRENT_DATE,
    status VARCHAR(30) NOT NULL DEFAULT 'ACTIVE',
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_health_record_patient FOREIGN KEY (patient_id) REFERENCES patient(patient_id) ON DELETE RESTRICT,
    CONSTRAINT chk_health_record_status CHECK (status IN ('ACTIVE', 'LOCKED'))
);

-- Medical Disease History
CREATE TABLE medical_history (
    history_id VARCHAR(20) PRIMARY KEY,
    patient_id VARCHAR(20) NOT NULL,
    disease_name VARCHAR(255) NOT NULL,
    diagnosis_date DATE NOT NULL,
    description TEXT,
    status VARCHAR(30) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_medical_history_patient FOREIGN KEY (patient_id) REFERENCES patient(patient_id) ON DELETE CASCADE,
    CONSTRAINT chk_medical_history_status CHECK (status IN ('ONGOING', 'PAST', 'TREATED')),
    CONSTRAINT chk_medical_history_date CHECK (diagnosis_date <= CURRENT_DATE)
);

-- Drug Allergy History
CREATE TABLE drug_allergy (
    allergy_id VARCHAR(20) PRIMARY KEY,
    patient_id VARCHAR(20) NOT NULL,
    active_ingredient VARCHAR(255) NOT NULL,
    severity VARCHAR(30) NOT NULL,
    clinical_manifestation TEXT,
    recorded_date DATE NOT NULL DEFAULT CURRENT_DATE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_drug_allergy_patient FOREIGN KEY (patient_id) REFERENCES patient(patient_id) ON DELETE CASCADE,
    CONSTRAINT chk_drug_allergy_severity CHECK (severity IN ('MILD', 'MODERATE', 'ANAPHYLAXIS')),
    CONSTRAINT chk_drug_allergy_date CHECK (recorded_date <= CURRENT_DATE)
);

-- ------------------------------------------------------------------------------
-- 2. Patient Web Portal & Outpatient Encounter Group
-- ------------------------------------------------------------------------------

-- Outpatient Appointment Booking
CREATE TABLE appointment (
    appointment_id VARCHAR(20) PRIMARY KEY,
    patient_id VARCHAR(20) NOT NULL,
    doctor_id VARCHAR(20),
    department VARCHAR(100) NOT NULL,
    appointment_datetime TIMESTAMP WITH TIME ZONE NOT NULL,
    reason_for_visit TEXT NOT NULL,
    status VARCHAR(30) NOT NULL DEFAULT 'SCHEDULED',
    notes TEXT,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_appointment_patient FOREIGN KEY (patient_id) REFERENCES patient(patient_id) ON DELETE CASCADE,
    CONSTRAINT fk_appointment_doctor FOREIGN KEY (doctor_id) REFERENCES medical_staff(staff_id) ON DELETE SET NULL,
    CONSTRAINT chk_appointment_status CHECK (status IN ('PENDING_CONFIRMATION', 'SCHEDULED', 'CHECKED_IN', 'CANCELLED', 'COMPLETED'))
);

-- Clinical Outpatient Examination
CREATE TABLE clinical_encounter (
    encounter_id VARCHAR(20) PRIMARY KEY,
    patient_id VARCHAR(20) NOT NULL,
    doctor_id VARCHAR(20) NOT NULL,
    encounter_time TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    chief_complaint TEXT NOT NULL,
    clinical_symptoms TEXT NOT NULL,
    icd10_code VARCHAR(20),
    diagnosis_name VARCHAR(255),
    treatment_conclusion TEXT,
    triage_level VARCHAR(20),
    priority_order INT,
    queue_number INT,
    status VARCHAR(30) NOT NULL DEFAULT 'WAITING',
    is_locked BOOLEAN NOT NULL DEFAULT FALSE,
    locking_note VARCHAR(100),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_clinical_encounter_patient FOREIGN KEY (patient_id) REFERENCES patient(patient_id) ON DELETE RESTRICT,
    CONSTRAINT fk_clinical_encounter_doctor FOREIGN KEY (doctor_id) REFERENCES medical_staff(staff_id) ON DELETE RESTRICT,
    CONSTRAINT chk_clinical_encounter_triage CHECK (triage_level IS NULL OR triage_level IN ('RED', 'ORANGE', 'YELLOW', 'BLUE', 'GREEN')),
    CONSTRAINT chk_clinical_encounter_priority CHECK (priority_order IS NULL OR (priority_order >= 1 AND priority_order <= 5)),
    CONSTRAINT chk_clinical_encounter_status CHECK (status IN ('WAITING', 'IN_PROGRESS', 'AWAITING_LAB', 'COMPLETED'))
);

-- Post-Lock Clinical Addendum
CREATE TABLE clinical_addendum (
    addendum_id VARCHAR(20) PRIMARY KEY,
    encounter_id VARCHAR(20) NOT NULL,
    created_by_doctor_id VARCHAR(20) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    supplemental_content TEXT NOT NULL,
    justification VARCHAR(255) NOT NULL,
    is_locked BOOLEAN NOT NULL DEFAULT TRUE,
    CONSTRAINT fk_clinical_addendum_encounter FOREIGN KEY (encounter_id) REFERENCES clinical_encounter(encounter_id) ON DELETE RESTRICT,
    CONSTRAINT fk_clinical_addendum_doctor FOREIGN KEY (created_by_doctor_id) REFERENCES medical_staff(staff_id) ON DELETE RESTRICT
);

-- Paraclinical Diagnostic Order
CREATE TABLE paraclinical_order (
    order_id VARCHAR(20) PRIMARY KEY,
    encounter_id VARCHAR(20) NOT NULL UNIQUE,
    ordering_doctor_id VARCHAR(20) NOT NULL,
    order_time TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    provisional_diagnosis VARCHAR(500) NOT NULL,
    overall_status VARCHAR(30) NOT NULL DEFAULT 'PENDING',
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_paraclinical_order_encounter FOREIGN KEY (encounter_id) REFERENCES clinical_encounter(encounter_id) ON DELETE RESTRICT,
    CONSTRAINT fk_paraclinical_order_doctor FOREIGN KEY (ordering_doctor_id) REFERENCES medical_staff(staff_id) ON DELETE RESTRICT,
    CONSTRAINT chk_paraclinical_order_status CHECK (overall_status IN ('PENDING', 'PROCESSING', 'COMPLETED'))
);

-- Paraclinical Order Detail / Result
CREATE TABLE paraclinical_order_detail (
    detail_id VARCHAR(20) PRIMARY KEY,
    order_id VARCHAR(20) NOT NULL,
    service_name VARCHAR(255) NOT NULL,
    service_type VARCHAR(50) NOT NULL,
    quantitative_result VARCHAR(255),
    qualitative_conclusion TEXT,
    media_file_path VARCHAR(500),
    detail_status VARCHAR(30) NOT NULL DEFAULT 'PENDING',
    completed_time TIMESTAMP WITH TIME ZONE,
    executed_by_staff_id VARCHAR(20),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_paraclinical_detail_order FOREIGN KEY (order_id) REFERENCES paraclinical_order(order_id) ON DELETE CASCADE,
    CONSTRAINT fk_paraclinical_detail_staff FOREIGN KEY (executed_by_staff_id) REFERENCES medical_staff(staff_id) ON DELETE SET NULL,
    CONSTRAINT chk_paraclinical_service_type CHECK (service_type IN ('LABORATORY', 'IMAGING')),
    CONSTRAINT chk_paraclinical_detail_status CHECK (detail_status IN ('PENDING', 'PROCESSING', 'COMPLETED'))
);

-- ------------------------------------------------------------------------------
-- 3. Pharmacy & Medication Safety Group
-- ------------------------------------------------------------------------------

-- Medication Catalog
CREATE TABLE medication (
    medication_id VARCHAR(20) PRIMARY KEY,
    brand_name VARCHAR(255) NOT NULL,
    active_ingredient VARCHAR(255) NOT NULL,
    strength VARCHAR(100) NOT NULL,
    unit_of_measure VARCHAR(50) NOT NULL,
    route_of_administration VARCHAR(50) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- Electronic Prescription
CREATE TABLE prescription (
    prescription_id VARCHAR(20) PRIMARY KEY,
    encounter_id VARCHAR(20) NOT NULL,
    prescribing_doctor_id VARCHAR(20) NOT NULL,
    prescribed_time TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    doctor_instructions VARCHAR(500),
    status VARCHAR(30) NOT NULL DEFAULT 'DRAFT',
    original_prescription_id VARCHAR(20),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_prescription_encounter FOREIGN KEY (encounter_id) REFERENCES clinical_encounter(encounter_id) ON DELETE RESTRICT,
    CONSTRAINT fk_prescription_doctor FOREIGN KEY (prescribing_doctor_id) REFERENCES medical_staff(staff_id) ON DELETE RESTRICT,
    CONSTRAINT fk_prescription_original FOREIGN KEY (original_prescription_id) REFERENCES prescription(prescription_id) ON DELETE SET NULL,
    CONSTRAINT chk_prescription_status CHECK (status IN ('DRAFT', 'LOCKED', 'CANCELLED'))
);

-- Prescription Item Line Detail
CREATE TABLE prescription_item (
    item_id VARCHAR(20) PRIMARY KEY,
    prescription_id VARCHAR(20) NOT NULL,
    medication_id VARCHAR(20) NOT NULL,
    quantity INT NOT NULL,
    daily_dosage VARCHAR(255) NOT NULL,
    duration_days INT NOT NULL,
    clinical_reason TEXT,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_prescription_item_prescription FOREIGN KEY (prescription_id) REFERENCES prescription(prescription_id) ON DELETE CASCADE,
    CONSTRAINT fk_prescription_item_medication FOREIGN KEY (medication_id) REFERENCES medication(medication_id) ON DELETE RESTRICT,
    CONSTRAINT chk_prescription_item_quantity CHECK (quantity > 0),
    CONSTRAINT chk_prescription_item_duration CHECK (duration_days >= 1)
);

-- Medication Safety Check Result (Allergy & DDI Snapshot)
CREATE TABLE medication_safety_check (
    check_id VARCHAR(20) PRIMARY KEY,
    prescription_id VARCHAR(20) NOT NULL,
    evaluation_time TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    allergy_check_result VARCHAR(50),
    allergy_severity VARCHAR(50),
    interaction_check_result VARCHAR(50),
    interaction_severity VARCHAR(50),
    warning_details JSONB DEFAULT '[]'::jsonb,
    override_decision VARCHAR(30) NOT NULL,
    clinical_justification TEXT,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_safety_check_prescription FOREIGN KEY (prescription_id) REFERENCES prescription(prescription_id) ON DELETE CASCADE,
    CONSTRAINT chk_safety_check_decision CHECK (override_decision IN ('ALLOW', 'WARNING', 'BLOCK'))
);

-- ------------------------------------------------------------------------------
-- 4. Inpatient Treatment & Bed Management Group
-- ------------------------------------------------------------------------------

-- Inpatient Medical Record
CREATE TABLE inpatient_record (
    inpatient_id VARCHAR(20) PRIMARY KEY,
    patient_id VARCHAR(20) NOT NULL,
    health_record_id VARCHAR(20) NOT NULL,
    admission_time TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    discharge_time TIMESTAMP WITH TIME ZONE,
    department VARCHAR(100) NOT NULL,
    admission_diagnosis VARCHAR(255) NOT NULL,
    status VARCHAR(30) NOT NULL DEFAULT 'INITIALIZED',
    attending_doctor_id VARCHAR(20) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_inpatient_patient FOREIGN KEY (patient_id) REFERENCES patient(patient_id) ON DELETE RESTRICT,
    CONSTRAINT fk_inpatient_health_record FOREIGN KEY (health_record_id) REFERENCES health_record(record_id) ON DELETE RESTRICT,
    CONSTRAINT fk_inpatient_doctor FOREIGN KEY (attending_doctor_id) REFERENCES medical_staff(staff_id) ON DELETE RESTRICT,
    CONSTRAINT chk_inpatient_status CHECK (status IN ('INITIALIZED', 'UNDER_TREATMENT', 'DISCHARGED')),
    CONSTRAINT chk_inpatient_discharge_time CHECK (discharge_time IS NULL OR discharge_time >= admission_time)
);

-- Hospital Bed Master
CREATE TABLE hospital_bed (
    bed_id VARCHAR(20) PRIMARY KEY,
    room_number VARCHAR(50) NOT NULL,
    department VARCHAR(100) NOT NULL,
    status VARCHAR(30) NOT NULL DEFAULT 'AVAILABLE',
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_hospital_bed_status CHECK (status IN ('AVAILABLE', 'OCCUPIED', 'PENDING_DISINFECTION', 'MAINTENANCE'))
);

-- Bed Allocation & Transfer History
CREATE TABLE bed_usage_history (
    usage_history_id VARCHAR(20) PRIMARY KEY,
    inpatient_id VARCHAR(20) NOT NULL,
    bed_id VARCHAR(20) NOT NULL,
    start_time TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    end_time TIMESTAMP WITH TIME ZONE,
    release_reason VARCHAR(50),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_bed_history_inpatient FOREIGN KEY (inpatient_id) REFERENCES inpatient_record(inpatient_id) ON DELETE CASCADE,
    CONSTRAINT fk_bed_history_bed FOREIGN KEY (bed_id) REFERENCES hospital_bed(bed_id) ON DELETE RESTRICT,
    CONSTRAINT chk_bed_history_reason CHECK (release_reason IS NULL OR release_reason IN ('DISCHARGE', 'DEPARTMENT_TRANSFER', 'BED_TRANSFER')),
    CONSTRAINT chk_bed_history_duration CHECK (end_time IS NULL OR end_time >= start_time)
);

-- Daily Clinical Progress Note
CREATE TABLE daily_progress_note (
    note_id VARCHAR(20) PRIMARY KEY,
    inpatient_id VARCHAR(20) NOT NULL,
    recorded_by_doctor_id VARCHAR(20) NOT NULL,
    recorded_time TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    clinical_progress TEXT NOT NULL,
    treatment_orders TEXT,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_progress_note_inpatient FOREIGN KEY (inpatient_id) REFERENCES inpatient_record(inpatient_id) ON DELETE CASCADE,
    CONSTRAINT fk_progress_note_doctor FOREIGN KEY (recorded_by_doctor_id) REFERENCES medical_staff(staff_id) ON DELETE RESTRICT
);

-- ------------------------------------------------------------------------------
-- 5. Real-Time Vital Signs & Emergency Alert Group
-- ------------------------------------------------------------------------------

-- Vital Signs Telemetry Record
CREATE TABLE vital_sign (
    vital_id VARCHAR(20) PRIMARY KEY,
    patient_id VARCHAR(20) NOT NULL,
    encounter_id VARCHAR(20),
    inpatient_id VARCHAR(20),
    recorded_by_nurse_id VARCHAR(20) NOT NULL,
    measurement_context VARCHAR(30) NOT NULL,
    measured_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    pulse INT,
    temperature NUMERIC(4,1),
    systolic_blood_pressure INT,
    diastolic_blood_pressure INT,
    respiratory_rate INT,
    spo2 NUMERIC(4,1),
    consciousness_level VARCHAR(5) NOT NULL,
    supplemental_oxygen BOOLEAN NOT NULL DEFAULT FALSE,
    news2_score INT,
    triage_level VARCHAR(20),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_vital_sign_patient FOREIGN KEY (patient_id) REFERENCES patient(patient_id) ON DELETE RESTRICT,
    CONSTRAINT fk_vital_sign_encounter FOREIGN KEY (encounter_id) REFERENCES clinical_encounter(encounter_id) ON DELETE SET NULL,
    CONSTRAINT fk_vital_sign_inpatient FOREIGN KEY (inpatient_id) REFERENCES inpatient_record(inpatient_id) ON DELETE SET NULL,
    CONSTRAINT fk_vital_sign_nurse FOREIGN KEY (recorded_by_nurse_id) REFERENCES medical_staff(staff_id) ON DELETE RESTRICT,
    CONSTRAINT chk_vital_sign_context CHECK (measurement_context IN ('TRIAGE', 'INPATIENT')),
    CONSTRAINT chk_vital_sign_pulse CHECK (pulse IS NULL OR (pulse >= 0 AND pulse <= 300)),
    CONSTRAINT chk_vital_sign_temp CHECK (temperature IS NULL OR (temperature >= 30.0 AND temperature <= 45.0)),
    CONSTRAINT chk_vital_sign_sbp CHECK (systolic_blood_pressure IS NULL OR (systolic_blood_pressure >= 40 AND systolic_blood_pressure <= 300)),
    CONSTRAINT chk_vital_sign_dbp CHECK (diastolic_blood_pressure IS NULL OR (diastolic_blood_pressure >= 20 AND diastolic_blood_pressure <= 200)),
    CONSTRAINT chk_vital_sign_rr CHECK (respiratory_rate IS NULL OR (respiratory_rate >= 0 AND respiratory_rate <= 80)),
    CONSTRAINT chk_vital_sign_spo2 CHECK (spo2 IS NULL OR (spo2 >= 0.0 AND spo2 <= 100.0)),
    CONSTRAINT chk_vital_sign_avpu CHECK (consciousness_level IN ('A', 'V', 'P', 'U')),
    CONSTRAINT chk_vital_sign_news2 CHECK (news2_score IS NULL OR news2_score >= 0),
    CONSTRAINT chk_vital_sign_triage CHECK (triage_level IS NULL OR triage_level IN ('RED', 'ORANGE', 'YELLOW', 'BLUE', 'GREEN'))
);

-- Emergency Medical Alert
CREATE TABLE medical_alert (
    alert_id VARCHAR(20) PRIMARY KEY,
    vital_id VARCHAR(20) NOT NULL,
    triggered_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    severity VARCHAR(20) NOT NULL,
    alert_message TEXT NOT NULL,
    patient_location VARCHAR(255),
    delivery_channel VARCHAR(50) DEFAULT 'SSE',
    resolution_status VARCHAR(30) NOT NULL DEFAULT 'TRIGGERED',
    acknowledged_at TIMESTAMP WITH TIME ZONE,
    resolved_by_staff_id VARCHAR(20),
    resolution_notes TEXT,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_medical_alert_vital FOREIGN KEY (vital_id) REFERENCES vital_sign(vital_id) ON DELETE CASCADE,
    CONSTRAINT fk_medical_alert_staff FOREIGN KEY (resolved_by_staff_id) REFERENCES medical_staff(staff_id) ON DELETE SET NULL,
    CONSTRAINT chk_medical_alert_severity CHECK (severity IN ('RED', 'ORANGE', 'YELLOW', 'BLUE', 'GREEN')),
    CONSTRAINT chk_medical_alert_status CHECK (resolution_status IN ('TRIGGERED', 'ACKNOWLEDGED', 'RESOLVED'))
);

-- ------------------------------------------------------------------------------
-- 6. Append-Only System Audit Log Group
-- ------------------------------------------------------------------------------

-- System Audit Log
CREATE TABLE system_audit_log (
    log_id BIGSERIAL PRIMARY KEY,
    actor_id VARCHAR(20),
    actor_name VARCHAR(100),
    actor_role VARCHAR(50),
    timestamp TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    action VARCHAR(50) NOT NULL,
    entity_name VARCHAR(100) NOT NULL,
    entity_id VARCHAR(50),
    status VARCHAR(20) NOT NULL,
    ip_address VARCHAR(45),
    change_diff JSONB,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_audit_log_actor FOREIGN KEY (actor_id) REFERENCES medical_staff(staff_id) ON DELETE SET NULL,
    CONSTRAINT chk_audit_log_action CHECK (action IN ('LOGIN', 'LOGOUT', 'VIEW', 'ADD', 'UPDATE', 'CANCEL', 'LOCK', 'AUTO_LOCK', 'DELETE', 'EXPORT')),
    CONSTRAINT chk_audit_log_status CHECK (status IN ('SUCCESS', 'FAILURE'))
);

-- ------------------------------------------------------------------------------
-- 7. High-Performance Indexing Strategy
-- ------------------------------------------------------------------------------

-- Indexes for Person, Medical Staff, and Patient Lookups
CREATE INDEX idx_person_citizen_id ON person(citizen_id);
CREATE INDEX idx_person_phone_number ON person(phone_number);
CREATE INDEX idx_person_full_name ON person(full_name);
CREATE INDEX idx_medical_staff_username ON medical_staff(username);
CREATE INDEX idx_medical_staff_role ON medical_staff(role);
CREATE INDEX idx_patient_insurance_number ON patient(insurance_number);
CREATE INDEX idx_patient_person_id ON patient(person_id);
CREATE INDEX idx_health_record_patient_id ON health_record(patient_id);
CREATE INDEX idx_medical_history_patient_id ON medical_history(patient_id);
CREATE INDEX idx_drug_allergy_patient_id ON drug_allergy(patient_id);

-- Indexes for Appointments & Clinical Outpatient Encounters
CREATE INDEX idx_appointment_patient_id ON appointment(patient_id);
CREATE INDEX idx_appointment_doctor_id ON appointment(doctor_id);
CREATE INDEX idx_appointment_datetime ON appointment(appointment_datetime);
CREATE INDEX idx_appointment_status ON appointment(status);
CREATE INDEX idx_clinical_encounter_patient_id ON clinical_encounter(patient_id);
CREATE INDEX idx_clinical_encounter_doctor_id ON clinical_encounter(doctor_id);
CREATE INDEX idx_clinical_encounter_time ON clinical_encounter(encounter_time);
CREATE INDEX idx_clinical_encounter_status ON clinical_encounter(status);
CREATE INDEX idx_clinical_encounter_is_locked ON clinical_encounter(is_locked);
CREATE INDEX idx_clinical_addendum_encounter_id ON clinical_addendum(encounter_id);

-- Indexes for Paraclinical Diagnostics
CREATE INDEX idx_paraclinical_order_encounter_id ON paraclinical_order(encounter_id);
CREATE INDEX idx_paraclinical_order_status ON paraclinical_order(overall_status);
CREATE INDEX idx_paraclinical_detail_order_id ON paraclinical_order_detail(order_id);
CREATE INDEX idx_paraclinical_detail_status ON paraclinical_order_detail(detail_status);

-- Indexes for Medications & Prescriptions
CREATE INDEX idx_medication_brand_name ON medication(brand_name);
CREATE INDEX idx_medication_active_ingredient ON medication(active_ingredient);
CREATE INDEX idx_prescription_encounter_id ON prescription(encounter_id);
CREATE INDEX idx_prescription_doctor_id ON prescription(prescribing_doctor_id);
CREATE INDEX idx_prescription_status ON prescription(status);
CREATE INDEX idx_prescription_item_prescription_id ON prescription_item(prescription_id);
CREATE INDEX idx_prescription_item_medication_id ON prescription_item(medication_id);
CREATE INDEX idx_med_safety_check_prescription_id ON medication_safety_check(prescription_id);

-- Indexes for Inpatient Treatment & Bed Tracking
CREATE INDEX idx_inpatient_record_patient_id ON inpatient_record(patient_id);
CREATE INDEX idx_inpatient_record_health_record_id ON inpatient_record(health_record_id);
CREATE INDEX idx_inpatient_record_doctor_id ON inpatient_record(attending_doctor_id);
CREATE INDEX idx_inpatient_record_status ON inpatient_record(status);
CREATE INDEX idx_hospital_bed_department ON hospital_bed(department);
CREATE INDEX idx_hospital_bed_status ON hospital_bed(status);
CREATE INDEX idx_bed_usage_history_inpatient_id ON bed_usage_history(inpatient_id);
CREATE INDEX idx_bed_usage_history_bed_id ON bed_usage_history(bed_id);
CREATE INDEX idx_daily_progress_note_inpatient_id ON daily_progress_note(inpatient_id);

-- Indexes for Vitals & Emergency Alerts
CREATE INDEX idx_vital_sign_patient_id ON vital_sign(patient_id);
CREATE INDEX idx_vital_sign_encounter_id ON vital_sign(encounter_id);
CREATE INDEX idx_vital_sign_inpatient_id ON vital_sign(inpatient_id);
CREATE INDEX idx_vital_sign_measured_at ON vital_sign(measured_at);
CREATE INDEX idx_vital_sign_news2 ON vital_sign(news2_score);
CREATE INDEX idx_medical_alert_vital_id ON medical_alert(vital_id);
CREATE INDEX idx_medical_alert_severity ON medical_alert(severity);
CREATE INDEX idx_medical_alert_status ON medical_alert(resolution_status);
CREATE INDEX idx_medical_alert_triggered_at ON medical_alert(triggered_at);

-- Indexes for System Audit Log
CREATE INDEX idx_system_audit_log_timestamp ON system_audit_log(timestamp);
CREATE INDEX idx_system_audit_log_actor_id ON system_audit_log(actor_id);
CREATE INDEX idx_system_audit_log_action ON system_audit_log(action);
CREATE INDEX idx_system_audit_log_entity ON system_audit_log(entity_name, entity_id);
