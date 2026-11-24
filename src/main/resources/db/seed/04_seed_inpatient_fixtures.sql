-- ==============================================================================
-- HPMS Seed Data: 04_seed_inpatient_fixtures.sql
-- Description: Development fixtures for bedside vital sign monitoring (UC-REC-05.*): two admitted patients under
--              treatment in the General Inpatient Ward, each in a bed. Bed management and admission (UC-INCARE)
--              are not built yet, so these rows stand in for them; replace them with real admissions once they are.
-- Requires: 01_seed_departments.sql, 02_seed_role_accounts.sql
-- ==============================================================================

-- The seeded nurse works in the inpatient ward as well as the emergency department
INSERT INTO staff_department (id, department_code, staff_id)
SELECT 'stf_dept_005', 'DEP_INPATIENT', 'stf_nurse_001'
WHERE NOT EXISTS (SELECT 1 FROM staff_department WHERE id = 'stf_dept_005');

-- The seeded doctor is the attending doctor of the ward
INSERT INTO staff_department (id, department_code, staff_id)
SELECT 'stf_dept_006', 'DEP_INPATIENT', 'stf_doctor_001'
WHERE NOT EXISTS (SELECT 1 FROM staff_department WHERE id = 'stf_dept_006');

-- Two patients (the patient code is the SRS format BN-YY-xxxx)
INSERT INTO patient (
    patient_id, full_name, date_of_birth, gender, phone_number, address,
    emergency_contact_name, emergency_contact_phone, registration_date
)
VALUES
    ('BN-26-9001', 'Tran Van B', '1968-02-11', 'MALE', '0911000001', '8 Le Loi, District 1, HCMC',
     'Tran Thi C (Spouse)', '0911000101', CURRENT_DATE),
    ('BN-26-9002', 'Nguyen Thi D', '1975-09-30', 'FEMALE', '0911000002', '21 Hai Ba Trung, District 3, HCMC',
     'Nguyen Van E (Son)', '0911000102', CURRENT_DATE);

INSERT INTO health_record (record_id, patient_id, created_date, status)
VALUES
    ('rec_BN-26-9001', 'BN-26-9001', CURRENT_DATE, 'ACTIVE'),
    ('rec_BN-26-9002', 'BN-26-9002', CURRENT_DATE, 'ACTIVE');

-- Beds of the ward (the SRS example uses Bed-302A)
INSERT INTO bed (bed_id, room_number, department_code, bed_status)
VALUES
    ('Bed-302A', '302', 'DEP_INPATIENT', 'OCCUPIED'),
    ('Bed-302B', '302', 'DEP_INPATIENT', 'OCCUPIED'),
    ('Bed-303A', '303', 'DEP_INPATIENT', 'AVAILABLE');

-- Admissions under treatment (DangDieuTri)
INSERT INTO inpatient_record (
    inpatient_id, record_id, admission_date_time, admitting_department_code, admission_diagnosis,
    status, attending_doctor_id, current_bed_id
)
VALUES
    ('inp_seed_001', 'rec_BN-26-9001', CURRENT_TIMESTAMP - INTERVAL '2 days', 'DEP_INPATIENT',
     'Viem phoi cong dong', 'UNDER_TREATMENT', 'stf_doctor_001', 'Bed-302A'),
    ('inp_seed_002', 'rec_BN-26-9002', CURRENT_TIMESTAMP - INTERVAL '1 day', 'DEP_INPATIENT',
     'Tang huyet ap do 2', 'UNDER_TREATMENT', 'stf_doctor_001', 'Bed-302B');

INSERT INTO bed_usage_history (history_id, inpatient_id, bed_id, start_time)
VALUES
    ('bu_seed_001', 'inp_seed_001', 'Bed-302A', CURRENT_TIMESTAMP - INTERVAL '2 days'),
    ('bu_seed_002', 'inp_seed_002', 'Bed-302B', CURRENT_TIMESTAMP - INTERVAL '1 day');
