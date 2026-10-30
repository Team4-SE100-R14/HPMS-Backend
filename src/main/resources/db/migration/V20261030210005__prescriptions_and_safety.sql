-- ==============================================================================
-- Migration V20261030210005: Pharmacy, Electronic Prescriptions & Medication Safety
-- ==============================================================================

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

-- Indexes for Pharmacy & Prescriptions
CREATE INDEX idx_prescription_encounter ON prescription(encounter_id);
CREATE INDEX idx_prescription_doctor    ON prescription(doctor_id);
CREATE INDEX idx_prescription_det_presc ON prescription_detail(prescription_id);
CREATE INDEX idx_prescription_det_med   ON prescription_detail(medication_id);
CREATE INDEX idx_safety_check_presc     ON medication_safety_check(prescription_id);
