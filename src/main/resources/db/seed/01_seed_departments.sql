-- ==============================================================================
-- HPMS Seed Data: 01_seed_departments.sql
-- Description: Essential departments required for hospital staff assignment
-- ==============================================================================

INSERT INTO department (department_code, department_name, department_type, is_active)
VALUES
    ('DEP_ADMIN',       'Administration & Hospital Management', 'ADMINISTRATIVE', TRUE),
    ('DEP_INTERNAL',    'Department of Internal Medicine',      'CLINICAL',       TRUE),
    ('DEP_EMERGENCY',   'Emergency & Critical Care (ICU)',      'EMERGENCY',      TRUE),
    ('DEP_LABORATORY',  'Laboratory & Diagnostic Testing',      'PARACLINICAL',   TRUE),
    ('DEP_IMAGING',     'Diagnostic Imaging & Radiography',     'PARACLINICAL',   TRUE),
    ('DEP_PEDIATRICS',  'Department of Pediatrics',             'CLINICAL',       TRUE),
    ('DEP_CARDIOLOGY',  'Department of Cardiology',             'CLINICAL',       TRUE),
    ('DEP_SURGERY',     'General & Laparoscopic Surgery',       'CLINICAL',       TRUE);
