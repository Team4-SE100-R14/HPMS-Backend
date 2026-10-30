-- ==============================================================================
-- HPMS (Hospital & Patient Management System) - Database Migration
-- Flyway Script: V1__init_hpms_schema.sql
-- Target Database: PostgreSQL 16.1
-- Description: Initializes all 34 core domain entity tables strictly aligned
--              with the Draw.io ERD specifications.
--              - Identifiers are standardized in English.
--              - Enum columns use explicit CHECK (col IN (...)) constraints.
--              - Foreign keys use explicit CONSTRAINT fk_... FOREIGN KEY references.
-- ==============================================================================

-- ------------------------------------------------------------------------------
-- 1. Administrative Catalogs & Foundation Group
-- ------------------------------------------------------------------------------

-- Department Master (Khoa phòng)
CREATE TABLE department (
    department_code VARCHAR(50)  PRIMARY KEY,
    department_name VARCHAR(255) NOT NULL,
    department_type VARCHAR(50)  NOT NULL,
    is_active       BOOLEAN      NOT NULL DEFAULT TRUE
);

-- ICD-10 Diagnostic Catalog (Danh mục chẩn đoán ICD-10)
CREATE TABLE icd10_diagnosis (
    icd10_code         VARCHAR(20)  PRIMARY KEY,
    disease_name_vi    VARCHAR(255) NOT NULL,
    disease_name_en    VARCHAR(255),
    specialty_group    VARCHAR(100),
    is_chronic_disease BOOLEAN      NOT NULL DEFAULT FALSE,
    is_active          BOOLEAN      NOT NULL DEFAULT TRUE
);

-- Paraclinical Service Catalog (Danh mục dịch vụ Cận lâm sàng)
CREATE TABLE paraclinical_service (
    service_code              VARCHAR(50)  PRIMARY KEY,
    service_name              VARCHAR(255) NOT NULL,
    service_type              VARCHAR(50)  NOT NULL,
    description               TEXT,
    requires_media_attachment BOOLEAN      NOT NULL DEFAULT FALSE,
    is_active                 BOOLEAN      NOT NULL DEFAULT TRUE,
    CONSTRAINT chk_paraclinical_service_type CHECK (service_type IN ('LABORATORY', 'IMAGING'))
);

-- Medication Formulary Catalog (Danh mục thuốc & Dược phẩm)
CREATE TABLE medication (
    medication_id        VARCHAR(50)  PRIMARY KEY,
    commercial_name      VARCHAR(255) NOT NULL,
    active_ingredient    VARCHAR(255) NOT NULL,
    dosage_strength      VARCHAR(100) NOT NULL,
    unit_of_measure      VARCHAR(50)  NOT NULL,
    administration_route VARCHAR(50)  NOT NULL,
    medication_code      VARCHAR(50)  UNIQUE,
    dosage_form          VARCHAR(100),
    is_active            BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at           TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at           TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- Drug Interaction Reference Matrix (Ma trận tương tác thuốc)
CREATE TABLE drug_interaction (
    interaction_id VARCHAR(50) PRIMARY KEY,
    ingredient_a   VARCHAR(255) NOT NULL,
    ingredient_b   VARCHAR(255) NOT NULL,
    severity       VARCHAR(30)  NOT NULL,
    description    TEXT,
    CONSTRAINT chk_drug_interaction_severity CHECK (severity IN ('SEVERE', 'MODERATE', 'MILD', 'NghiemTrong', 'TrungBinh', 'Nhe'))
);

-- ------------------------------------------------------------------------------
-- 2. Identity, Access Management & Personnel Group
-- ------------------------------------------------------------------------------

-- User Authentication Account (Tài khoản người dùng hệ thống)
CREATE TABLE user_account (
    user_id                 VARCHAR(50)  PRIMARY KEY,
    username                VARCHAR(50)  NOT NULL UNIQUE,
    password_hash           VARCHAR(255) NOT NULL,
    role                    VARCHAR(50)  NOT NULL,
    is_active               BOOLEAN      NOT NULL DEFAULT TRUE,
    mfa_enabled             BOOLEAN      NOT NULL DEFAULT TRUE,
    mfa_enrolled            BOOLEAN      NOT NULL DEFAULT FALSE,
    mfa_secret_encrypted    VARCHAR(255),
    last_login_at           TIMESTAMP WITH TIME ZONE,
    recovery_code_remaining INT          NOT NULL DEFAULT 0,
    created_at              TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_user_account_role CHECK (role IN ('NURSE', 'DOCTOR', 'PARACLINICAL_TECHNICIAN', 'ADMIN', 'PATIENT'))
);

-- User Active Session (Phiên đăng nhập người dùng)
CREATE TABLE session (
    id            VARCHAR(50) PRIMARY KEY,
    user_id       VARCHAR(50) NOT NULL,
    refresh_token VARCHAR(500) NOT NULL,
    access_token  TEXT,
    created_at    TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    expired_at    TIMESTAMP WITH TIME ZONE NOT NULL,
    revoke_at     TIMESTAMP WITH TIME ZONE,
    CONSTRAINT fk_session_user FOREIGN KEY (user_id) REFERENCES user_account(user_id) ON DELETE CASCADE
);

-- Multi-Factor Authentication Recovery Backup Codes (Mã sao lưu MFA)
CREATE TABLE mfa_recovery_code (
    recovery_code_id VARCHAR(50)  PRIMARY KEY,
    user_id          VARCHAR(50)  NOT NULL,
    code_hash        VARCHAR(255) NOT NULL,
    is_used          BOOLEAN      NOT NULL DEFAULT FALSE,
    used_at          TIMESTAMP WITH TIME ZONE,
    created_at       TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_mfa_recovery_user FOREIGN KEY (user_id) REFERENCES user_account(user_id) ON DELETE CASCADE
);

-- Medical Personnel Master (Nhân viên y tế)
CREATE TABLE medical_staff (
    staff_id            VARCHAR(50)  PRIMARY KEY,
    account_id          VARCHAR(50),
    full_name           VARCHAR(100) NOT NULL,
    date_of_birth       DATE         NOT NULL,
    gender              VARCHAR(10)  NOT NULL,
    citizen_id          VARCHAR(12)  UNIQUE,
    phone_number        VARCHAR(15)  NOT NULL,
    address             VARCHAR(255) NOT NULL,
    role                VARCHAR(50)  NOT NULL,
    department_code     VARCHAR(50),
    created_at          TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at          TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_medical_staff_account FOREIGN KEY (account_id) REFERENCES user_account(user_id) ON DELETE SET NULL,
    CONSTRAINT fk_medical_staff_dept FOREIGN KEY (department_code) REFERENCES department(department_code) ON DELETE SET NULL,
    CONSTRAINT chk_medical_staff_gender CHECK (gender IN ('MALE', 'FEMALE', 'OTHER')),
    CONSTRAINT chk_medical_staff_role CHECK (role IN ('NURSE', 'DOCTOR', 'PARACLINICAL TECHNICIAN', 'PARACLINICAL_TECHNICIAN', 'ADMIN'))
);

-- Staff Department Assignment Cross-Reference (Phân bổ phòng ban nhân sự)
CREATE TABLE staff_department (
    id              VARCHAR(50) PRIMARY KEY,
    department_code VARCHAR(50) NOT NULL,
    staff_id        VARCHAR(50) NOT NULL,
    CONSTRAINT fk_staff_dept_dept FOREIGN KEY (department_code) REFERENCES department(department_code) ON DELETE CASCADE,
    CONSTRAINT fk_staff_dept_staff FOREIGN KEY (staff_id) REFERENCES medical_staff(staff_id) ON DELETE CASCADE
);

-- Patient Master Demographics (Bệnh nhân)
CREATE TABLE patient (
    patient_id              VARCHAR(50)  PRIMARY KEY,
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
    user_id                 VARCHAR(50),
    created_at              TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at              TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_patient_user FOREIGN KEY (user_id) REFERENCES user_account(user_id) ON DELETE SET NULL,
    CONSTRAINT chk_patient_gender CHECK (gender IN ('MALE', 'FEMALE', 'OTHER'))
);

-- ------------------------------------------------------------------------------
-- 3. Patient Health Booklet & Historical Profiles
-- ------------------------------------------------------------------------------

-- Longitudinal Digital Health Record (Sổ sức khỏe cá nhân)
CREATE TABLE health_record (
    record_id    VARCHAR(50) PRIMARY KEY,
    patient_id   VARCHAR(50) NOT NULL UNIQUE,
    created_date DATE        NOT NULL DEFAULT CURRENT_DATE,
    status       VARCHAR(30) NOT NULL DEFAULT 'ACTIVE',
    created_at   TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at   TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_health_record_patient FOREIGN KEY (patient_id) REFERENCES patient(patient_id) ON DELETE RESTRICT,
    CONSTRAINT chk_health_record_status CHECK (status IN ('ACTIVE', 'LOCKED'))
);

-- Medical Disease History (Tiền sử bệnh án)
CREATE TABLE medical_history (
    history_id     VARCHAR(50)  PRIMARY KEY,
    record_id      VARCHAR(50)  NOT NULL,
    condition_name VARCHAR(255) NOT NULL,
    diagnosis_date DATE         NOT NULL,
    description    TEXT,
    status         VARCHAR(30)  NOT NULL,
    created_at     TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at     TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_medical_history_record FOREIGN KEY (record_id) REFERENCES health_record(record_id) ON DELETE CASCADE,
    CONSTRAINT chk_medical_history_status CHECK (status IN ('ONGOING', 'PAST', 'TREATED')),
    CONSTRAINT chk_medical_history_date CHECK (diagnosis_date <= CURRENT_DATE)
);

-- Drug Allergy Profile (Tiền sử dị ứng thuốc)
CREATE TABLE drug_allergy_history (
    allergy_id             VARCHAR(50)  PRIMARY KEY,
    patient_id             VARCHAR(50)  NOT NULL,
    active_ingredient      VARCHAR(255) NOT NULL,
    severity               VARCHAR(30)  NOT NULL,
    clinical_manifestation TEXT,
    recorded_date          DATE         NOT NULL DEFAULT CURRENT_DATE,
    allergy_code           VARCHAR(20),
    is_active              BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at             TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at             TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_drug_allergy_patient FOREIGN KEY (patient_id) REFERENCES patient(patient_id) ON DELETE CASCADE,
    CONSTRAINT chk_drug_allergy_severity CHECK (severity IN ('MILD', 'MODERATE', 'ANAPHYLAXIS', 'SEVERE')),
    CONSTRAINT chk_drug_allergy_date CHECK (recorded_date <= CURRENT_DATE)
);

-- ------------------------------------------------------------------------------
-- 4. Outpatient Examination & Paraclinical Workstation
-- ------------------------------------------------------------------------------

-- Clinical Outpatient Examination Encounter (Phiếu khám lâm sàng ngoại trú)
CREATE TABLE clinical_encounter (
    encounter_id           VARCHAR(50) PRIMARY KEY,
    patient_id             VARCHAR(50) NOT NULL,
    record_id              VARCHAR(50) NOT NULL,
    doctor_id              VARCHAR(50) NOT NULL,
    exam_date_time         TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    chief_complaint        TEXT        NOT NULL,
    clinical_symptoms      TEXT,
    preliminary_icd10_code VARCHAR(20),
    final_icd10_code       VARCHAR(20),
    treatment_conclusion   TEXT,
    acuity_category        VARCHAR(20),
    priority_level         INT,
    queue_number           INT,
    status                 VARCHAR(30) NOT NULL DEFAULT 'WAITING',
    is_locked              BOOLEAN     NOT NULL DEFAULT FALSE,
    closure_note           VARCHAR(255),
    created_at             TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    completion_time        TIMESTAMP WITH TIME ZONE,
    locked_at              TIMESTAMP WITH TIME ZONE,
    locked_by              VARCHAR(50),
    CONSTRAINT fk_encounter_patient FOREIGN KEY (patient_id) REFERENCES patient(patient_id) ON DELETE RESTRICT,
    CONSTRAINT fk_encounter_record FOREIGN KEY (record_id) REFERENCES health_record(record_id) ON DELETE RESTRICT,
    CONSTRAINT fk_encounter_doctor FOREIGN KEY (doctor_id) REFERENCES medical_staff(staff_id) ON DELETE RESTRICT,
    CONSTRAINT fk_encounter_preliminary_icd FOREIGN KEY (preliminary_icd10_code) REFERENCES icd10_diagnosis(icd10_code) ON DELETE SET NULL,
    CONSTRAINT fk_encounter_final_icd FOREIGN KEY (final_icd10_code) REFERENCES icd10_diagnosis(icd10_code) ON DELETE SET NULL,
    CONSTRAINT fk_encounter_locked_by FOREIGN KEY (locked_by) REFERENCES medical_staff(staff_id) ON DELETE SET NULL,
    CONSTRAINT chk_encounter_acuity CHECK (acuity_category IS NULL OR acuity_category IN ('EMERGENCY', 'NON_EMERGENCY')),
    CONSTRAINT chk_encounter_priority CHECK (priority_level IS NULL OR (priority_level >= 1 AND priority_level <= 5)),
    CONSTRAINT chk_encounter_status CHECK (status IN ('WAITING', 'IN_PROGRESS', 'AWAITING_LAB', 'COMPLETED'))
);

-- Post-Lock Clinical Addendum (Phụ lục chỉnh sửa sau khóa bệnh án)
CREATE TABLE clinical_addendum (
    addendum_id          VARCHAR(50)  PRIMARY KEY,
    encounter_id         VARCHAR(50)  NOT NULL,
    addendum_content     TEXT         NOT NULL,
    reason_for_addendum  VARCHAR(255) NOT NULL,
    created_by_doctor_id VARCHAR(50)  NOT NULL,
    created_at           TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    is_locked            BOOLEAN      NOT NULL DEFAULT TRUE,
    CONSTRAINT fk_addendum_encounter FOREIGN KEY (encounter_id) REFERENCES clinical_encounter(encounter_id) ON DELETE RESTRICT,
    CONSTRAINT fk_addendum_doctor FOREIGN KEY (created_by_doctor_id) REFERENCES medical_staff(staff_id) ON DELETE RESTRICT
);

-- Paraclinical Diagnostic Order Master (Phiếu chỉ định Cận lâm sàng)
CREATE TABLE paraclinical_order (
    order_id              VARCHAR(50) PRIMARY KEY,
    encounter_id          VARCHAR(50) NOT NULL UNIQUE,
    order_date_time       TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    provisional_diagnosis VARCHAR(500),
    overall_status        VARCHAR(30) NOT NULL DEFAULT 'PENDING',
    ordered_by            VARCHAR(50),
    created_at            TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at            TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_paraclinical_order_encounter FOREIGN KEY (encounter_id) REFERENCES clinical_encounter(encounter_id) ON DELETE RESTRICT,
    CONSTRAINT fk_paraclinical_order_staff FOREIGN KEY (ordered_by) REFERENCES medical_staff(staff_id) ON DELETE SET NULL,
    CONSTRAINT chk_paraclinical_order_status CHECK (overall_status IN ('PENDING', 'PROCESSING', 'COMPLETED'))
);

-- Paraclinical Order Detail Item (Chi tiết chỉ định Cận lâm sàng)
CREATE TABLE paraclinical_order_detail (
    detail_id              VARCHAR(50) PRIMARY KEY,
    order_id               VARCHAR(50) NOT NULL,
    service_code           VARCHAR(50) NOT NULL,
    service_type           VARCHAR(50) NOT NULL,
    quantitative_result    VARCHAR(255),
    qualitative_conclusion TEXT,
    detail_status          VARCHAR(30) NOT NULL DEFAULT 'PENDING',
    completed_time         TIMESTAMP WITH TIME ZONE,
    technician_id          VARCHAR(50),
    created_at             TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at             TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_paraclinical_detail_order FOREIGN KEY (order_id) REFERENCES paraclinical_order(order_id) ON DELETE CASCADE,
    CONSTRAINT fk_paraclinical_detail_service FOREIGN KEY (service_code) REFERENCES paraclinical_service(service_code) ON DELETE RESTRICT,
    CONSTRAINT fk_paraclinical_detail_technician FOREIGN KEY (technician_id) REFERENCES medical_staff(staff_id) ON DELETE SET NULL,
    CONSTRAINT chk_paraclinical_detail_service_type CHECK (service_type IN ('LABORATORY', 'IMAGING')),
    CONSTRAINT chk_paraclinical_detail_status CHECK (detail_status IN ('PENDING', 'PROCESSING', 'COMPLETED'))
);

-- Media Diagnostic Attachments (Tệp đính kèm kết quả hình ảnh CDHA/XN)
CREATE TABLE media_attachment (
    attachment_id         VARCHAR(50)  PRIMARY KEY,
    detail_id             VARCHAR(50)  NOT NULL,
    original_file_name    VARCHAR(255) NOT NULL,
    stored_file_name      VARCHAR(255) NOT NULL,
    file_path             VARCHAR(500) NOT NULL,
    mime_type             VARCHAR(100) NOT NULL,
    file_size_bytes       BIGINT       NOT NULL,
    sha256_hash           VARCHAR(64),
    uploaded_by_staff_id  VARCHAR(50),
    uploaded_at           TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_media_detail FOREIGN KEY (detail_id) REFERENCES paraclinical_order_detail(detail_id) ON DELETE CASCADE,
    CONSTRAINT fk_media_uploader FOREIGN KEY (uploaded_by_staff_id) REFERENCES medical_staff(staff_id) ON DELETE SET NULL
);

-- ------------------------------------------------------------------------------
-- 5. Pharmacy, Electronic Prescription & Safety Audit Group
-- ------------------------------------------------------------------------------

-- Electronic Prescription Header (Đơn thuốc điện tử)
CREATE TABLE prescription (
    prescription_id        VARCHAR(50) PRIMARY KEY,
    encounter_id           VARCHAR(50) NOT NULL,
    doctor_id              VARCHAR(50) NOT NULL,
    prescribed_date_time   TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    doctor_instructions    VARCHAR(500),
    status                 VARCHAR(30) NOT NULL DEFAULT 'DRAFT',
    parent_prescription_id VARCHAR(50),
    replacement_reason     TEXT,
    prescription_code      VARCHAR(50),
    created_at             TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at             TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_prescription_encounter FOREIGN KEY (encounter_id) REFERENCES clinical_encounter(encounter_id) ON DELETE RESTRICT,
    CONSTRAINT fk_prescription_doctor FOREIGN KEY (doctor_id) REFERENCES medical_staff(staff_id) ON DELETE RESTRICT,
    CONSTRAINT fk_prescription_parent FOREIGN KEY (parent_prescription_id) REFERENCES prescription(prescription_id) ON DELETE SET NULL,
    CONSTRAINT chk_prescription_status CHECK (status IN ('DRAFT', 'LOCKED', 'CANCELLED'))
);

-- Electronic Prescription Line Detail (Chi tiết đơn thuốc)
CREATE TABLE prescription_detail (
    detail_id            VARCHAR(50)  PRIMARY KEY,
    prescription_id      VARCHAR(50)  NOT NULL,
    medication_id        VARCHAR(50)  NOT NULL,
    quantity             INT          NOT NULL,
    dosage_instructions  VARCHAR(255),
    administration_route VARCHAR(50),
    usage_frequency      VARCHAR(100),
    duration_days        INT          NOT NULL,
    CONSTRAINT fk_prescription_detail_presc FOREIGN KEY (prescription_id) REFERENCES prescription(prescription_id) ON DELETE CASCADE,
    CONSTRAINT fk_prescription_detail_med FOREIGN KEY (medication_id) REFERENCES medication(medication_id) ON DELETE RESTRICT,
    CONSTRAINT chk_prescription_detail_quantity CHECK (quantity > 0),
    CONSTRAINT chk_prescription_detail_duration CHECK (duration_days >= 1)
);

-- Medication Safety Check Snapshot (Kiểm tra an toàn đơn thuốc - Dị ứng & DDI)
CREATE TABLE medication_safety_check (
    check_id               VARCHAR(50) PRIMARY KEY,
    prescription_id        VARCHAR(50) NOT NULL,
    doctor_id              VARCHAR(50) NOT NULL,
    evaluation_date_time   TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    allergy_check_result   VARCHAR(50),
    allergy_severity       VARCHAR(50),
    ddi_check_result       VARCHAR(50),
    ddi_severity           VARCHAR(50),
    warning_list_json      JSONB DEFAULT '[]'::jsonb,
    system_decision        VARCHAR(30) NOT NULL,
    clinical_justification TEXT,
    interaction_source     VARCHAR(50) DEFAULT 'rxcheck / internal',
    created_at             TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_safety_check_presc FOREIGN KEY (prescription_id) REFERENCES prescription(prescription_id) ON DELETE CASCADE,
    CONSTRAINT fk_safety_check_doctor FOREIGN KEY (doctor_id) REFERENCES medical_staff(staff_id) ON DELETE RESTRICT,
    CONSTRAINT chk_safety_check_decision CHECK (system_decision IN ('ALLOW', 'WARNING', 'BLOCK'))
);

-- ------------------------------------------------------------------------------
-- 6. Inpatient Management & Hospital Bed Operations
-- ------------------------------------------------------------------------------

-- Hospital Bed Master (Giường bệnh)
CREATE TABLE bed (
    bed_id          VARCHAR(50)  PRIMARY KEY,
    room_number     VARCHAR(50)  NOT NULL,
    department_code VARCHAR(50)  NOT NULL,
    bed_status      VARCHAR(30)  NOT NULL DEFAULT 'AVAILABLE',
    created_at      TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_bed_dept FOREIGN KEY (department_code) REFERENCES department(department_code) ON DELETE RESTRICT,
    CONSTRAINT chk_bed_status CHECK (bed_status IN ('AVAILABLE', 'OCCUPIED', 'PENDING_DISINFECTION', 'MAINTENANCE'))
);

-- Bed Status Audit History (Lịch sử trạng thái giường)
CREATE TABLE bed_status_history (
    bed_status_history_id VARCHAR(50) PRIMARY KEY,
    bed_id                VARCHAR(50) NOT NULL,
    old_status            VARCHAR(30),
    new_status            VARCHAR(30) NOT NULL,
    changed_at            TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    changed_by_user_id    VARCHAR(50),
    reason                VARCHAR(255),
    CONSTRAINT fk_bed_status_bed FOREIGN KEY (bed_id) REFERENCES bed(bed_id) ON DELETE CASCADE,
    CONSTRAINT fk_bed_status_user FOREIGN KEY (changed_by_user_id) REFERENCES medical_staff(staff_id) ON DELETE SET NULL
);

-- Inpatient Medical Record (Bệnh án nội trú)
CREATE TABLE inpatient_record (
    inpatient_id              VARCHAR(50)  PRIMARY KEY,
    record_id                 VARCHAR(50)  NOT NULL,
    admission_date_time       TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    discharge_date_time       TIMESTAMP WITH TIME ZONE,
    admitting_department_code VARCHAR(50)  NOT NULL,
    admission_diagnosis       VARCHAR(255) NOT NULL,
    status                    VARCHAR(30)  NOT NULL DEFAULT 'INITIALIZED',
    attending_doctor_id       VARCHAR(50)  NOT NULL,
    current_bed_id            VARCHAR(50),
    discharge_conclusion      TEXT,
    follow_up_instructions    TEXT,
    locked_at                 TIMESTAMP WITH TIME ZONE,
    icd10_code                VARCHAR(20),
    created_at                TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at                TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_inpatient_record_hr FOREIGN KEY (record_id) REFERENCES health_record(record_id) ON DELETE RESTRICT,
    CONSTRAINT fk_inpatient_record_dept FOREIGN KEY (admitting_department_code) REFERENCES department(department_code) ON DELETE RESTRICT,
    CONSTRAINT fk_inpatient_record_doctor FOREIGN KEY (attending_doctor_id) REFERENCES medical_staff(staff_id) ON DELETE RESTRICT,
    CONSTRAINT fk_inpatient_record_bed FOREIGN KEY (current_bed_id) REFERENCES bed(bed_id) ON DELETE SET NULL,
    CONSTRAINT fk_inpatient_record_icd FOREIGN KEY (icd10_code) REFERENCES icd10_diagnosis(icd10_code) ON DELETE SET NULL,
    CONSTRAINT chk_inpatient_status CHECK (status IN ('INITIALIZED', 'UNDER_TREATMENT', 'DISCHARGED')),
    CONSTRAINT chk_inpatient_discharge_time CHECK (discharge_date_time IS NULL OR discharge_date_time >= admission_date_time)
);

-- Bed Allocation & Transfer History (Lịch sử sử dụng và điều chuyển giường)
CREATE TABLE bed_usage_history (
    history_id     VARCHAR(50) PRIMARY KEY,
    inpatient_id   VARCHAR(50) NOT NULL,
    bed_id         VARCHAR(50) NOT NULL,
    start_time     TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    end_time       TIMESTAMP WITH TIME ZONE,
    release_reason VARCHAR(50),
    created_at     TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_bed_usage_inpatient FOREIGN KEY (inpatient_id) REFERENCES inpatient_record(inpatient_id) ON DELETE CASCADE,
    CONSTRAINT fk_bed_usage_bed FOREIGN KEY (bed_id) REFERENCES bed(bed_id) ON DELETE RESTRICT,
    CONSTRAINT chk_bed_usage_reason CHECK (release_reason IS NULL OR release_reason IN ('DISCHARGE', 'DEPARTMENT_TRANSFER', 'BED_TRANSFER')),
    CONSTRAINT chk_bed_usage_duration CHECK (end_time IS NULL OR end_time >= start_time)
);

-- Inpatient Daily Progress Notes (Diễn biến bệnh án nội trú theo ca)
CREATE TABLE inpatient_progress_note (
    note_id            VARCHAR(50) PRIMARY KEY,
    inpatient_id       VARCHAR(50) NOT NULL,
    doctor_id          VARCHAR(50) NOT NULL,
    note_date_time     TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    clinical_narrative TEXT        NOT NULL,
    care_instructions  TEXT,
    is_locked          BOOLEAN     NOT NULL DEFAULT FALSE,
    created_at         TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_progress_note_inpatient FOREIGN KEY (inpatient_id) REFERENCES inpatient_record(inpatient_id) ON DELETE CASCADE,
    CONSTRAINT fk_progress_note_doctor FOREIGN KEY (doctor_id) REFERENCES medical_staff(staff_id) ON DELETE RESTRICT
);

-- ------------------------------------------------------------------------------
-- 7. Real-Time Telemetry & Emergency Alert Engine
-- ------------------------------------------------------------------------------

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

-- ------------------------------------------------------------------------------
-- 8. Analytics, AI Insights & Audit Trail Group
-- ------------------------------------------------------------------------------

-- Monthly Operational Aggregated Metrics (Chỉ số hoạt động bệnh viện hàng tháng)
CREATE TABLE monthly_operational_metrics (
    metric_id                   VARCHAR(50)   PRIMARY KEY,
    report_month                VARCHAR(7)    NOT NULL UNIQUE,
    total_outpatient_visits     INT           NOT NULL DEFAULT 0,
    emergency_visits_count      INT           NOT NULL DEFAULT 0,
    total_inpatient_admissions  INT           NOT NULL DEFAULT 0,
    bed_occupancy_rate          NUMERIC(5, 2) NOT NULL DEFAULT 0.0,
    avg_length_of_stay_days     NUMERIC(5, 2) NOT NULL DEFAULT 0.0,
    top_diseases_json           JSONB         DEFAULT '[]'::jsonb,
    total_prescriptions         INT           NOT NULL DEFAULT 0,
    safety_override_count       INT           NOT NULL DEFAULT 0,
    is_closed                   BOOLEAN       NOT NULL DEFAULT FALSE,
    closed_at                   TIMESTAMP WITH TIME ZONE,
    created_at                  TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- Monthly AI Hospital Operational Insight Report (Báo cáo phân tích AI hàng tháng)
CREATE TABLE monthly_ai_report (
    report_id              VARCHAR(50) PRIMARY KEY,
    report_month           VARCHAR(7)  NOT NULL,
    comparison_period      VARCHAR(50),
    input_metrics_snapshot JSONB,
    ai_insight_full        TEXT,
    ai_insight_summary     TEXT,
    fact_check_status      VARCHAR(30),
    trigger_mode           VARCHAR(30),
    triggered_by_admin_id  VARCHAR(50),
    generated_at           TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    email_dispatched_at    TIMESTAMP WITH TIME ZONE,
    zalo_dispatched_at     TIMESTAMP WITH TIME ZONE,
    CONSTRAINT fk_monthly_ai_admin FOREIGN KEY (triggered_by_admin_id) REFERENCES medical_staff(staff_id) ON DELETE SET NULL
);

-- Report Export Historical Log (Nhật ký trích xuất báo cáo dữ liệu)
CREATE TABLE report_export_log (
    report_export_id     VARCHAR(50)  PRIMARY KEY,
    report_code          VARCHAR(50)  NOT NULL,
    report_name          VARCHAR(255) NOT NULL,
    generated_by_user_id VARCHAR(50),
    generated_at         TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    filter_criteria_json JSONB,
    output_format        VARCHAR(20)  NOT NULL,
    file_name            VARCHAR(255) NOT NULL,
    row_count            BIGINT       NOT NULL DEFAULT 0,
    sha256_hash          VARCHAR(64),
    status               VARCHAR(30)  NOT NULL,
    duration_ms          INT          NOT NULL DEFAULT 0,
    CONSTRAINT fk_report_export_user FOREIGN KEY (generated_by_user_id) REFERENCES medical_staff(staff_id) ON DELETE SET NULL
);

-- Append-Only System Audit Log (Nhật ký kiểm toán hệ thống PHI/HIPAA)
CREATE TABLE system_audit_log (
    log_id           VARCHAR(50) PRIMARY KEY,
    actor_id         VARCHAR(50),
    action_timestamp TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    action_type      VARCHAR(50)  NOT NULL,
    data_entity      VARCHAR(100) NOT NULL,
    target_id        VARCHAR(50),
    outcome          VARCHAR(20)  NOT NULL,
    change_diff      JSONB,
    created_at       TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_audit_log_actor FOREIGN KEY (actor_id) REFERENCES user_account(user_id) ON DELETE SET NULL,
    CONSTRAINT chk_audit_log_action CHECK (action_type IN ('LOGIN', 'LOGOUT', 'VIEW', 'ADD', 'UPDATE', 'CANCEL', 'LOCK', 'AUTO_LOCK', 'DELETE', 'EXPORT')),
    CONSTRAINT chk_audit_log_outcome CHECK (outcome IN ('SUCCESS', 'FAILURE'))
);

-- ==============================================================================
-- High-Performance Strategic Indexes
-- ==============================================================================

-- Security & IAM
CREATE INDEX idx_user_account_username   ON user_account(username);
CREATE INDEX idx_user_account_role       ON user_account(role);
CREATE INDEX idx_session_user_id         ON session(user_id);
CREATE INDEX idx_mfa_recovery_user_id    ON mfa_recovery_code(user_id);

-- Staff & Departments
CREATE INDEX idx_medical_staff_account    ON medical_staff(account_id);
CREATE INDEX idx_medical_staff_role       ON medical_staff(role);
CREATE INDEX idx_medical_staff_dept       ON medical_staff(department_code);
CREATE INDEX idx_staff_department_staff   ON staff_department(staff_id);
CREATE INDEX idx_staff_department_dept    ON staff_department(department_code);

-- Patients & Health Booklet
CREATE INDEX idx_patient_citizen_id      ON patient(citizen_id);
CREATE INDEX idx_patient_insurance       ON patient(health_insurance_number);
CREATE INDEX idx_patient_user_id         ON patient(user_id);
CREATE INDEX idx_health_record_patient   ON health_record(patient_id);
CREATE INDEX idx_medical_history_record  ON medical_history(record_id);
CREATE INDEX idx_drug_allergy_patient    ON drug_allergy_history(patient_id);

-- Encounters & Paraclinical Diagnostics
CREATE INDEX idx_encounter_patient       ON clinical_encounter(patient_id);
CREATE INDEX idx_encounter_record        ON clinical_encounter(record_id);
CREATE INDEX idx_encounter_doctor        ON clinical_encounter(doctor_id);
CREATE INDEX idx_encounter_date          ON clinical_encounter(exam_date_time);
CREATE INDEX idx_encounter_status        ON clinical_encounter(status);
CREATE INDEX idx_addendum_encounter      ON clinical_addendum(encounter_id);
CREATE INDEX idx_paraclinical_order_enc  ON paraclinical_order(encounter_id);
CREATE INDEX idx_paraclinical_det_order  ON paraclinical_order_detail(order_id);
CREATE INDEX idx_paraclinical_det_svc    ON paraclinical_order_detail(service_code);
CREATE INDEX idx_media_detail            ON media_attachment(detail_id);

-- Pharmacy & Prescriptions
CREATE INDEX idx_medication_code         ON medication(medication_code);
CREATE INDEX idx_medication_active       ON medication(active_ingredient);
CREATE INDEX idx_prescription_encounter  ON prescription(encounter_id);
CREATE INDEX idx_prescription_doctor     ON prescription(doctor_id);
CREATE INDEX idx_prescription_det_presc  ON prescription_detail(prescription_id);
CREATE INDEX idx_prescription_det_med    ON prescription_detail(medication_id);
CREATE INDEX idx_safety_check_presc      ON medication_safety_check(prescription_id);

-- Inpatient & Bed Tracking
CREATE INDEX idx_bed_dept                ON bed(department_code);
CREATE INDEX idx_bed_status              ON bed(bed_status);
CREATE INDEX idx_bed_status_hist_bed     ON bed_status_history(bed_id);
CREATE INDEX idx_inpatient_record_hr     ON inpatient_record(record_id);
CREATE INDEX idx_inpatient_record_doctor ON inpatient_record(attending_doctor_id);
CREATE INDEX idx_inpatient_record_dept   ON inpatient_record(admitting_department_code);
CREATE INDEX idx_inpatient_record_bed    ON inpatient_record(current_bed_id);
CREATE INDEX idx_bed_usage_inpatient     ON bed_usage_history(inpatient_id);
CREATE INDEX idx_bed_usage_bed           ON bed_usage_history(bed_id);
CREATE INDEX idx_progress_note_inpatient ON inpatient_progress_note(inpatient_id);

-- Vitals Telemetry & Emergency Alerts
CREATE INDEX idx_vitals_inpatient        ON vital_signs_record(inpatient_id);
CREATE INDEX idx_vitals_encounter        ON vital_signs_record(encounter_id);
CREATE INDEX idx_vitals_recorded_at      ON vital_signs_record(recorded_date_time);
CREATE INDEX idx_alert_vitals            ON medical_alert(vitals_id);
CREATE INDEX idx_alert_severity          ON medical_alert(severity);
CREATE INDEX idx_alert_status            ON medical_alert(processing_status);
CREATE INDEX idx_alert_detected_at       ON medical_alert(detected_time);
CREATE INDEX idx_alert_param_alert       ON medical_alert_parameter(alert_id);

-- Audit & Metrics
CREATE INDEX idx_audit_log_timestamp     ON system_audit_log(action_timestamp);
CREATE INDEX idx_audit_log_actor         ON system_audit_log(actor_id);
CREATE INDEX idx_audit_log_entity        ON system_audit_log(data_entity, target_id);
CREATE INDEX idx_report_export_user      ON report_export_log(generated_by_user_id);
CREATE INDEX idx_monthly_ai_month        ON monthly_ai_report(report_month);
