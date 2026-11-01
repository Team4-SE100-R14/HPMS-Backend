-- ==============================================================================
-- HPMS Seed Data: 02_seed_role_accounts.sql
-- Description: Seeds initial credentials and domain entities for every system role.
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
    -- 1. System Administrator
    ('usr_admin_001', 'admin', '$2a$10$p/pL5zuIfQxh81CgOjFDqO4rmzMHRZj.gHzWnofFITPvg8tYJ7Zo.', 'ADMIN', TRUE, FALSE, FALSE, 0),
    
    -- 2. Medical Doctor (Bác sĩ chuyên khoa)
    ('usr_doctor_001', 'doctor_john', '$2a$10$p/pL5zuIfQxh81CgOjFDqO4rmzMHRZj.gHzWnofFITPvg8tYJ7Zo.', 'DOCTOR', TRUE, FALSE, FALSE, 0),
    
    -- 3. Triage & Inpatient Nurse (Điều dưỡng viên)
    ('usr_nurse_001', 'nurse_mary', '$2a$10$p/pL5zuIfQxh81CgOjFDqO4rmzMHRZj.gHzWnofFITPvg8tYJ7Zo.', 'NURSE', TRUE, FALSE, FALSE, 0),
    
    -- 4. Paraclinical Lab Technician (Kỹ thuật viên cận lâm sàng)
    ('usr_technician_001', 'tech_alex', '$2a$10$p/pL5zuIfQxh81CgOjFDqO4rmzMHRZj.gHzWnofFITPvg8tYJ7Zo.', 'PARACLINICAL_TECHNICIAN', TRUE, FALSE, FALSE, 0),
    
    -- 5. Outpatient & Portal Patient (Bệnh nhân)
    ('usr_patient_001', 'patient_david', '$2a$10$p/pL5zuIfQxh81CgOjFDqO4rmzMHRZj.gHzWnofFITPvg8tYJ7Zo.', 'PATIENT', TRUE, FALSE, FALSE, 0);

-- 6. Receptionist & Triage Intake (Nhân viên tiếp đón)
INSERT INTO user_account (
    user_id, username, password_hash, role, is_active, mfa_enabled, mfa_enrolled, recovery_code_remaining
)
SELECT 'usr_receptionist_001', 'receptionist_emma', '$2a$10$p/pL5zuIfQxh81CgOjFDqO4rmzMHRZj.gHzWnofFITPvg8tYJ7Zo.', 'RECEPTIONIST', TRUE, FALSE, FALSE, 0
WHERE NOT EXISTS (SELECT 1 FROM user_account WHERE user_id = 'usr_receptionist_001');

-- ------------------------------------------------------------------------------
-- 2. Medical Staff Master Records
-- ------------------------------------------------------------------------------

INSERT INTO medical_staff (
    staff_id, account_id, full_name, date_of_birth, gender, citizen_id, phone_number, address, role, department_code
)
VALUES
    -- Admin Staff Profile (Facility-wide administrative clearance, no single department restriction)
    ('stf_admin_001', 'usr_admin_001', 'System Administrator', '1985-05-15', 'OTHER', '001085000001', '0901000001', '123 Hospital Administrative HQ, District 1, HCMC', 'ADMIN', NULL),

    -- Doctor Staff Profile (Assigned to Outpatient Clinic)
    ('stf_doctor_001', 'usr_doctor_001', 'Dr. Johnathan Doe, MD', '1982-08-20', 'MALE', '001082000002', '0902000002', '45 Clinical Way, District 5, HCMC', 'DOCTOR', 'DEP_OUTPATIENT'),

    -- Nurse Staff Profile (Assigned to Emergency Department)
    ('stf_nurse_001', 'usr_nurse_001', 'Mary Smith, BSN RN', '1990-11-12', 'FEMALE', '001090000003', '0903000003', '78 Healthcare Blvd, District 10, HCMC', 'NURSE', 'DEP_EMERGENCY'),

    -- Paraclinical Technician Profile (Assigned to Laboratory Department)
    ('stf_tech_001', 'usr_technician_001', 'Alexander Chen, MLS', '1993-03-25', 'MALE', '001093000004', '0904000004', '12 Lab Tech Road, District 3, HCMC', 'PARACLINICAL_TECHNICIAN', 'DEP_LABORATORY');

-- Receptionist Staff Profile (Assigned to Outpatient Admissions / Front Desk)
INSERT INTO medical_staff (
    staff_id, account_id, full_name, date_of_birth, gender, citizen_id, phone_number, address, role, department_code
)
SELECT 'stf_receptionist_001', 'usr_receptionist_001', 'Emma Watson', '1996-04-15', 'FEMALE', '001096000005', '0907000007', '15 Nguyen Du, District 1, HCMC', 'RECEPTIONIST', 'DEP_OUTPATIENT'
WHERE NOT EXISTS (SELECT 1 FROM medical_staff WHERE staff_id = 'stf_receptionist_001');

UPDATE medical_staff
SET department_code = 'DEP_OUTPATIENT'
WHERE staff_id = 'stf_receptionist_001' AND department_code IS NULL;

-- ------------------------------------------------------------------------------
-- 3. Staff Department Cross-Assignment
-- ------------------------------------------------------------------------------

INSERT INTO staff_department (id, department_code, staff_id)
VALUES
    ('stf_dept_001', 'DEP_OUTPATIENT', 'stf_doctor_001'),
    ('stf_dept_002', 'DEP_EMERGENCY',  'stf_nurse_001'),
    ('stf_dept_003', 'DEP_LABORATORY', 'stf_tech_001');

INSERT INTO staff_department (id, department_code, staff_id)
SELECT 'stf_dept_004', 'DEP_OUTPATIENT', 'stf_receptionist_001'
WHERE NOT EXISTS (SELECT 1 FROM staff_department WHERE id = 'stf_dept_004');

-- ------------------------------------------------------------------------------
-- 4. Patient Profile & Digital Health Record
-- ------------------------------------------------------------------------------

INSERT INTO patient (
    patient_id, full_name, date_of_birth, gender, citizen_id, phone_number, address,
    health_insurance_number, emergency_contact_name, emergency_contact_phone,
    registration_date, user_id
)
VALUES
    ('pat_001', 'David Miller', '1995-07-04', 'MALE', '079095000005', '0905000005',
    '24 Riverside Avenue, Binh Thanh District, HCMC', 'DN479095000005', 'Sarah Miller (Spouse)', '0906000006',
    CURRENT_DATE, 'usr_patient_001');

INSERT INTO health_record (record_id, patient_id, created_date, status)
VALUES
    ('rec_pat_001', 'pat_001', CURRENT_DATE, 'ACTIVE');
