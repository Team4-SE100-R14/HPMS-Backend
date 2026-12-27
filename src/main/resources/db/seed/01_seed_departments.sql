-- ==============================================================================
-- HPMS Seed Data: 01_seed_departments.sql
-- Description: Representative hospital departments aligned with UC v1.2
-- Scope: Emergency, Outpatient Clinic, General Inpatient Ward, Unified Paraclinical (CLS)
-- ==============================================================================

INSERT INTO department (department_code, department_name, department_type, has_beds, is_active)
VALUES
    ('DEP_EMERGENCY',    'Khoa Cấp cứu',         'EMERGENCY',    FALSE, TRUE),
    ('DEP_OUTPATIENT',   'Phòng khám Ngoại trú', 'OUTPATIENT',   FALSE, TRUE),
    ('DEP_INPATIENT',    'Khoa Nội trú',         'INPATIENT',    TRUE,  TRUE),
    ('DEP_PARACLINICAL', 'Khoa Cận lâm sàng',    'PARACLINICAL', FALSE, TRUE)
ON CONFLICT (department_code) DO NOTHING;
