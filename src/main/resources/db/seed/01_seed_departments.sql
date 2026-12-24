-- ==============================================================================
-- HPMS Seed Data: 01_seed_departments.sql
-- Description: The 5 representative hospital departments defined in the HPMS SRS
-- Scope: Emergency, Outpatient Clinic, General Inpatient Ward, Laboratory, Radiology
-- ==============================================================================

INSERT INTO department (department_code, department_name, department_type, has_beds, is_active)
VALUES
    ('DEP_EMERGENCY',   'Emergency Department',         'EMERGENCY',    FALSE, TRUE),
    ('DEP_OUTPATIENT',  'Outpatient Clinic',            'OUTPATIENT',   FALSE, TRUE),
    ('DEP_INPATIENT',   'General Inpatient Ward',       'INPATIENT',    TRUE,  TRUE),
    ('DEP_LABORATORY',  'Laboratory Department',        'PARACLINICAL', FALSE, TRUE),
    ('DEP_RADIOLOGY',   'Radiology Department',         'PARACLINICAL', FALSE, TRUE);
