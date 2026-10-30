-- ==============================================================================
-- Migration V20261030210003: Patient Health Booklet & Historical Profiles
-- ==============================================================================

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

-- Indexes for Health Records & Histories
CREATE INDEX idx_health_record_patient  ON health_record(patient_id);
CREATE INDEX idx_medical_history_record ON medical_history(record_id);
CREATE INDEX idx_drug_allergy_patient   ON drug_allergy_history(patient_id);
