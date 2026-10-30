-- ==============================================================================
-- Migration V20261030210001: Administrative Catalogs & System Foundations
-- ==============================================================================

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

-- Indexes for Catalogs
CREATE INDEX idx_medication_code   ON medication(medication_code);
CREATE INDEX idx_medication_active ON medication(active_ingredient);
