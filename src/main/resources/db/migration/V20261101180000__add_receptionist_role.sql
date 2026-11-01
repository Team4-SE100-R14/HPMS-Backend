-- ==============================================================================
-- Migration V20261101180000: Add Receptionist Role and Seed Account
-- ==============================================================================

-- 1. Expand role check constraint on user_account
ALTER TABLE user_account DROP CONSTRAINT IF EXISTS chk_user_account_role;
ALTER TABLE user_account ADD CONSTRAINT chk_user_account_role 
    CHECK (role IN ('NURSE', 'DOCTOR', 'PARACLINICAL_TECHNICIAN', 'ADMIN', 'PATIENT', 'RECEPTIONIST'));

-- 2. Expand role check constraint on medical_staff
ALTER TABLE medical_staff DROP CONSTRAINT IF EXISTS chk_medical_staff_role;
ALTER TABLE medical_staff ADD CONSTRAINT chk_medical_staff_role 
    CHECK (role IN ('NURSE', 'DOCTOR', 'PARACLINICAL_TECHNICIAN', 'PARACLINICAL TECHNICIAN', 'ADMIN', 'RECEPTIONIST'));

-- 3. Seed initial Receptionist user account (Default dev password: Password@123)
INSERT INTO user_account (
    user_id, username, password_hash, role, is_active, mfa_enabled, mfa_enrolled, recovery_code_remaining
)
SELECT
    'usr_receptionist_001',
    'receptionist_emma',
    '$2a$10$p/pL5zuIfQxh81CgOjFDqO4rmzMHRZj.gHzWnofFITPvg8tYJ7Zo.',
    'RECEPTIONIST',
    TRUE,
    FALSE,
    FALSE,
    0
WHERE NOT EXISTS (
    SELECT 1 FROM user_account WHERE user_id = 'usr_receptionist_001'
);

-- 4. Seed initial Receptionist staff profile
INSERT INTO medical_staff (
    staff_id, account_id, full_name, date_of_birth, gender, citizen_id, phone_number, address, role, department_code
)
SELECT
    'stf_receptionist_001',
    'usr_receptionist_001',
    'Emma Watson',
    '1996-04-15',
    'FEMALE',
    '001096000005',
    '0907000007',
    '15 Nguyen Du, District 1, HCMC',
    'RECEPTIONIST',
    NULL
WHERE NOT EXISTS (
    SELECT 1 FROM medical_staff WHERE staff_id = 'stf_receptionist_001'
);

-- Update department_code if DEP_OUTPATIENT already exists in department catalog
UPDATE medical_staff
SET department_code = 'DEP_OUTPATIENT'
WHERE staff_id = 'stf_receptionist_001'
  AND EXISTS (SELECT 1 FROM department WHERE department_code = 'DEP_OUTPATIENT');

-- 5. Cross-assign Receptionist to Outpatient Department if department catalog exists
INSERT INTO staff_department (id, department_code, staff_id)
SELECT
    'stf_dept_004',
    'DEP_OUTPATIENT',
    'stf_receptionist_001'
WHERE EXISTS (SELECT 1 FROM department WHERE department_code = 'DEP_OUTPATIENT')
  AND NOT EXISTS (SELECT 1 FROM staff_department WHERE id = 'stf_dept_004');
