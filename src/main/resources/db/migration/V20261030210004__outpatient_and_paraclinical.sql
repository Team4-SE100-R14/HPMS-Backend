-- ==============================================================================
-- Migration V20261030210004: Outpatient Examination & Paraclinical Workstation
-- ==============================================================================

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

-- Indexes for Encounters & Paraclinical Diagnostics
CREATE INDEX idx_encounter_patient      ON clinical_encounter(patient_id);
CREATE INDEX idx_encounter_record       ON clinical_encounter(record_id);
CREATE INDEX idx_encounter_doctor       ON clinical_encounter(doctor_id);
CREATE INDEX idx_encounter_date         ON clinical_encounter(exam_date_time);
CREATE INDEX idx_encounter_status       ON clinical_encounter(status);
CREATE INDEX idx_addendum_encounter     ON clinical_addendum(encounter_id);
CREATE INDEX idx_paraclinical_order_enc ON paraclinical_order(encounter_id);
CREATE INDEX idx_paraclinical_det_order ON paraclinical_order_detail(order_id);
CREATE INDEX idx_paraclinical_det_svc   ON paraclinical_order_detail(service_code);
CREATE INDEX idx_media_detail           ON media_attachment(detail_id);
