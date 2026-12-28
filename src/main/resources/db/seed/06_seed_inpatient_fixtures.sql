-- ==============================================================================
-- HPMS Seed Data: 06_seed_inpatient_fixtures.sql
-- Description: Development fixtures for bedside vital sign monitoring (UC-REC-05.*): two admitted patients under
--              treatment in the General Inpatient Ward, each in a bed, resolving staff IDs by account_id so it works
--              identically on fresh and legacy databases.
-- Requires: 01_seed_departments.sql, 02_seed_role_accounts.sql
-- ==============================================================================

-- The seeded nurse works in the inpatient ward as well as the emergency department
INSERT INTO staff_department (id, department_code, staff_id)
SELECT 'stf_dept_005', 'DEP_INPATIENT', staff_id
FROM medical_staff
WHERE account_id = 'usr_nurse_001'
ON CONFLICT DO NOTHING;

-- The seeded doctor is the attending doctor of the ward
INSERT INTO staff_department (id, department_code, staff_id)
SELECT 'stf_dept_006', 'DEP_INPATIENT', staff_id
FROM medical_staff
WHERE account_id = 'usr_doctor_001'
ON CONFLICT DO NOTHING;

-- Two patients (SRS format BN-YY-xxxx)
INSERT INTO patient (
    patient_id, full_name, date_of_birth, gender, citizen_id, phone_number, address,
    emergency_contact_name, emergency_contact_phone, registration_date
)
VALUES
    ('BN-26-9001', 'Tran Van B', '1968-02-11', 'MALE', '079068009001', '0911000001', '8 Le Loi, District 1, HCMC',
     'Tran Thi C (Spouse)', '0911000101', CURRENT_DATE),
    ('BN-26-9002', 'Nguyen Thi D', '1975-09-30', 'FEMALE', '079175009002', '0911000002', '21 Hai Ba Trung, District 3, HCMC',
     'Nguyen Van E (Son)', '0911000102', CURRENT_DATE)
ON CONFLICT DO NOTHING;

INSERT INTO health_record (record_id, patient_id, created_date, status)
VALUES
    ('HSSK-26-9001', 'BN-26-9001', CURRENT_DATE, 'ACTIVE'),
    ('HSSK-26-9002', 'BN-26-9002', CURRENT_DATE, 'ACTIVE')
ON CONFLICT DO NOTHING;

-- Beds of the ward (the SRS example uses Bed-302A)
INSERT INTO bed (bed_id, room_number, department_code, bed_status)
VALUES
    ('Bed-302A', '302', 'DEP_INPATIENT', 'OCCUPIED'),
    ('Bed-302B', '302', 'DEP_INPATIENT', 'OCCUPIED'),
    ('Bed-303A', '303', 'DEP_INPATIENT', 'AVAILABLE')
ON CONFLICT DO NOTHING;

-- Admissions under treatment (DangDieuTri, SRS format BA-YY-xxxx)
INSERT INTO inpatient_record (
    inpatient_id, record_id, admission_date_time, admitting_department_code, admission_diagnosis,
    status, attending_doctor_id, current_bed_id
)
SELECT
    v.inpatient_id,
    hr.record_id,
    v.admission_dt,
    'DEP_INPATIENT',
    v.diagnosis,
    'UNDER_TREATMENT',
    doc.staff_id,
    v.bed_id
FROM (
    VALUES
        ('BA-26-9001', 'BN-26-9001', CURRENT_TIMESTAMP - INTERVAL '2 days', 'Viem phoi cong dong', 'Bed-302A'),
        ('BA-26-9002', 'BN-26-9002', CURRENT_TIMESTAMP - INTERVAL '1 day',  'Tang huyet ap do 2',  'Bed-302B')
) AS v(inpatient_id, patient_id, admission_dt, diagnosis, bed_id)
JOIN health_record hr ON hr.patient_id = v.patient_id
JOIN medical_staff doc ON doc.account_id = 'usr_doctor_001'
WHERE NOT EXISTS (
    SELECT 1 FROM inpatient_record ir WHERE ir.record_id = hr.record_id AND ir.status = 'UNDER_TREATMENT'
)
ON CONFLICT DO NOTHING;

INSERT INTO bed_usage_history (history_id, inpatient_id, bed_id, start_time)
SELECT 'bu_seed_001', inpatient_id, 'Bed-302A', CURRENT_TIMESTAMP - INTERVAL '2 days'
FROM inpatient_record
WHERE current_bed_id = 'Bed-302A' AND status = 'UNDER_TREATMENT'
ON CONFLICT DO NOTHING;

INSERT INTO bed_usage_history (history_id, inpatient_id, bed_id, start_time)
SELECT 'bu_seed_002', inpatient_id, 'Bed-302B', CURRENT_TIMESTAMP - INTERVAL '1 day'
FROM inpatient_record
WHERE current_bed_id = 'Bed-302B' AND status = 'UNDER_TREATMENT'
ON CONFLICT DO NOTHING;
