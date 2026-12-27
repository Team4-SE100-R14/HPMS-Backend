-- ==============================================================================
-- HPMS Seed Data: 02_seed_role_accounts.sql
-- Description: Seeds initial credentials and SRS-aligned domain entities for every system role.
--              Safe to re-run on both fresh databases and legacy databases that already contain stf_* / pat_001.
-- Default Password for all seeded accounts: Password@123
-- BCrypt Hash: $2a$10$p/pL5zuIfQxh81CgOjFDqO4rmzMHRZj.gHzWnofFITPvg8tYJ7Zo.
-- ==============================================================================

-- ------------------------------------------------------------------------------
-- 1. User Accounts (IAM credentials)
-- ------------------------------------------------------------------------------

INSERT INTO user_account (
    user_id, username, password_hash, role, is_active, mfa_enabled, mfa_enrolled, recovery_code_remaining
)
VALUES
    ('usr_admin_001', 'admin', '$2a$10$p/pL5zuIfQxh81CgOjFDqO4rmzMHRZj.gHzWnofFITPvg8tYJ7Zo.', 'ADMIN', TRUE, FALSE, FALSE, 0),
    ('usr_doctor_001', 'doctor_john', '$2a$10$p/pL5zuIfQxh81CgOjFDqO4rmzMHRZj.gHzWnofFITPvg8tYJ7Zo.', 'DOCTOR', TRUE, FALSE, FALSE, 0),
    ('usr_nurse_001', 'nurse_mary', '$2a$10$p/pL5zuIfQxh81CgOjFDqO4rmzMHRZj.gHzWnofFITPvg8tYJ7Zo.', 'NURSE', TRUE, FALSE, FALSE, 0),
    ('usr_technician_001', 'tech_alex', '$2a$10$p/pL5zuIfQxh81CgOjFDqO4rmzMHRZj.gHzWnofFITPvg8tYJ7Zo.', 'PARACLINICAL_TECHNICIAN', TRUE, FALSE, FALSE, 0),
    ('usr_patient_001', 'patient_david', '$2a$10$p/pL5zuIfQxh81CgOjFDqO4rmzMHRZj.gHzWnofFITPvg8tYJ7Zo.', 'PATIENT', TRUE, FALSE, FALSE, 0),
    ('usr_receptionist_001', 'receptionist_emma', '$2a$10$p/pL5zuIfQxh81CgOjFDqO4rmzMHRZj.gHzWnofFITPvg8tYJ7Zo.', 'RECEPTIONIST', TRUE, FALSE, FALSE, 0)
ON CONFLICT DO NOTHING;

-- ------------------------------------------------------------------------------
-- 2. Medical Staff Master Records (SRS format: NV-YY-xxxx)
--    Guarded by both staff_id and account_id so legacy stf_* rows never duplicate account links.
-- ------------------------------------------------------------------------------

INSERT INTO medical_staff (
    staff_id, account_id, full_name, date_of_birth, gender, citizen_id, phone_number, address, role, department_code
)
SELECT 'NV-26-0001', 'usr_admin_001', 'System Administrator', DATE '1985-05-15', 'OTHER', '001085000001', '0901000001',
       '123 Hospital Administrative HQ, District 1, HCMC', 'ADMIN', NULL
WHERE NOT EXISTS (SELECT 1 FROM medical_staff WHERE staff_id = 'NV-26-0001' OR account_id = 'usr_admin_001');

INSERT INTO medical_staff (
    staff_id, account_id, full_name, date_of_birth, gender, citizen_id, phone_number, address, role, department_code
)
SELECT 'NV-26-0002', 'usr_doctor_001', 'Dr. Johnathan Doe, MD', DATE '1982-08-20', 'MALE', '001082000002', '0902000002',
       '45 Clinical Way, District 5, HCMC', 'DOCTOR', 'DEP_OUTPATIENT'
WHERE NOT EXISTS (SELECT 1 FROM medical_staff WHERE staff_id = 'NV-26-0002' OR account_id = 'usr_doctor_001');

INSERT INTO medical_staff (
    staff_id, account_id, full_name, date_of_birth, gender, citizen_id, phone_number, address, role, department_code
)
SELECT 'NV-26-0003', 'usr_nurse_001', 'Mary Smith, BSN RN', DATE '1990-11-12', 'FEMALE', '001090000003', '0903000003',
       '78 Healthcare Blvd, District 10, HCMC', 'NURSE', 'DEP_EMERGENCY'
WHERE NOT EXISTS (SELECT 1 FROM medical_staff WHERE staff_id = 'NV-26-0003' OR account_id = 'usr_nurse_001');

INSERT INTO medical_staff (
    staff_id, account_id, full_name, date_of_birth, gender, citizen_id, phone_number, address, role, department_code
)
SELECT 'NV-26-0004', 'usr_technician_001', 'Alexander Chen, MLS', DATE '1993-03-25', 'MALE', '001093000004', '0904000004',
       '12 Lab Tech Road, District 3, HCMC', 'PARACLINICAL_TECHNICIAN', 'DEP_PARACLINICAL'
WHERE NOT EXISTS (SELECT 1 FROM medical_staff WHERE staff_id = 'NV-26-0004' OR account_id = 'usr_technician_001');

-- Normalize legacy migration-seeded receptionist ID (stf_receptionist_001 -> NV-26-0005) only when unreferenced
DELETE FROM staff_department WHERE staff_id = 'stf_receptionist_001'
  AND NOT EXISTS (SELECT 1 FROM medical_staff WHERE staff_id = 'NV-26-0005')
  AND NOT EXISTS (SELECT 1 FROM report_export_log WHERE generated_by_user_id = 'stf_receptionist_001')
  AND NOT EXISTS (SELECT 1 FROM bed_status_history WHERE changed_by_user_id = 'stf_receptionist_001');

UPDATE medical_staff
SET staff_id = 'NV-26-0005', department_code = 'DEP_OUTPATIENT'
WHERE staff_id = 'stf_receptionist_001'
  AND NOT EXISTS (SELECT 1 FROM medical_staff WHERE staff_id = 'NV-26-0005')
  AND NOT EXISTS (SELECT 1 FROM staff_department WHERE staff_id = 'stf_receptionist_001');

INSERT INTO medical_staff (
    staff_id, account_id, full_name, date_of_birth, gender, citizen_id, phone_number, address, role, department_code
)
SELECT 'NV-26-0005', 'usr_receptionist_001', 'Emma Watson', DATE '1996-04-15', 'FEMALE', '001096000005', '0907000007',
       '15 Nguyen Du, District 1, HCMC', 'RECEPTIONIST', 'DEP_OUTPATIENT'
WHERE NOT EXISTS (SELECT 1 FROM medical_staff WHERE staff_id = 'NV-26-0005' OR account_id = 'usr_receptionist_001');

UPDATE medical_staff
SET department_code = 'DEP_OUTPATIENT'
WHERE account_id = 'usr_receptionist_001' AND department_code IS NULL;

-- ------------------------------------------------------------------------------
-- 3. Staff Department Cross-Assignment (resolves actual staff_id by account_id)
-- ------------------------------------------------------------------------------

INSERT INTO staff_department (id, department_code, staff_id)
SELECT 'stf_dept_001', 'DEP_OUTPATIENT', staff_id FROM medical_staff WHERE account_id = 'usr_doctor_001'
ON CONFLICT DO NOTHING;

INSERT INTO staff_department (id, department_code, staff_id)
SELECT 'stf_dept_002', 'DEP_EMERGENCY', staff_id FROM medical_staff WHERE account_id = 'usr_nurse_001'
ON CONFLICT DO NOTHING;

INSERT INTO staff_department (id, department_code, staff_id)
SELECT 'stf_dept_003', 'DEP_PARACLINICAL', staff_id FROM medical_staff WHERE account_id = 'usr_technician_001'
ON CONFLICT DO NOTHING;

INSERT INTO staff_department (id, department_code, staff_id)
SELECT 'stf_dept_004', 'DEP_OUTPATIENT', staff_id FROM medical_staff WHERE account_id = 'usr_receptionist_001'
ON CONFLICT DO NOTHING;

-- ------------------------------------------------------------------------------
-- 4. Patient Profile & Digital Health Record (SRS format: BN-YY-xxxx / HSSK-YY-xxxx)
-- ------------------------------------------------------------------------------

INSERT INTO patient (
    patient_id, full_name, date_of_birth, gender, citizen_id, phone_number, address,
    health_insurance_number, emergency_contact_name, emergency_contact_phone,
    registration_date, user_id
)
SELECT 'BN-26-0001', 'David Miller', DATE '1995-07-04', 'MALE', '079095000005', '0905000005',
       '24 Riverside Avenue, Binh Thanh District, HCMC', 'DN479095000005', 'Sarah Miller (Spouse)', '0906000006',
       CURRENT_DATE, 'usr_patient_001'
WHERE NOT EXISTS (SELECT 1 FROM patient WHERE patient_id = 'BN-26-0001' OR user_id = 'usr_patient_001');

INSERT INTO health_record (record_id, patient_id, created_date, status)
SELECT 'HSSK-26-0001', patient_id, CURRENT_DATE, 'ACTIVE'
FROM patient
WHERE user_id = 'usr_patient_001'
ON CONFLICT DO NOTHING;

-- Advance code_sequence counters past seeded SRS IDs so CodeGenerator never collides
INSERT INTO code_sequence (sequence_key, last_value)
VALUES
    ('NV-26', 5),
    ('BN-26', 1),
    ('HSSK-26', 1)
ON CONFLICT (sequence_key) DO UPDATE
    SET last_value = GREATEST(code_sequence.last_value, EXCLUDED.last_value);
