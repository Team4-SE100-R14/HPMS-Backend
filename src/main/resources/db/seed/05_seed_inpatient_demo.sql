-- ==============================================================================
-- HPMS Seed Data: 05_seed_inpatient_demo.sql
-- Description: Three inpatient admissions of the demo patient (pat_001), to see the patient portal's inpatient list
-- Scope: two discharged admissions (one without an ICD-10 code) and one still in treatment, which the list must leave out.
-- Run after 01_seed_departments.sql, 02_seed_role_accounts.sql and 04_seed_icd10_diagnoses.sql.
-- The inpatient_id values are stable identifiers. Safe to run more than once.
-- ==============================================================================

INSERT INTO inpatient_record (inpatient_id, record_id, admission_date_time, discharge_date_time,
                              admitting_department_code, admission_diagnosis, status, attending_doctor_id,
                              discharge_conclusion, follow_up_instructions, locked_at, icd10_code)
VALUES
    ('BA-26-0041', 'rec_pat_001', TIMESTAMPTZ '2026-08-12 09:00:00+07', TIMESTAMPTZ '2026-08-18 10:30:00+07',
     'DEP_INPATIENT', 'Viêm phổi, không xác định tác nhân', 'DISCHARGED', 'stf_doctor_001',
     'Viêm phổi cộng đồng đã điều trị ổn định. Tình trạng ra viện: ổn định, tiếp tục uống thuốc theo đơn.',
     'Tái khám sau 2 tuần; uống đủ liều kháng sinh.', TIMESTAMPTZ '2026-08-18 11:00:00+07', 'J18'),
    ('BA-26-0020', 'rec_pat_001', TIMESTAMPTZ '2026-03-03 14:00:00+07', TIMESTAMPTZ '2026-03-07 09:00:00+07',
     'DEP_INPATIENT', 'Sốt xuất huyết Dengue', 'DISCHARGED', 'stf_doctor_001',
     'Tình trạng ra viện: đỡ, hẹn tái khám sau 2 tuần.',
     'Nghỉ ngơi, uống nhiều nước.', TIMESTAMPTZ '2026-03-07 10:00:00+07', NULL),
    ('BA-26-0058', 'rec_pat_001', TIMESTAMPTZ '2026-11-15 08:30:00+07', NULL,
     'DEP_INPATIENT', 'Viêm phổi, không xác định tác nhân', 'UNDER_TREATMENT', 'stf_doctor_001',
     NULL, NULL, NULL, 'J18')
ON CONFLICT (inpatient_id) DO NOTHING;
