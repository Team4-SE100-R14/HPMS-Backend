-- ==============================================================================
-- HPMS Seed Data: 05_seed_inpatient_demo.sql
-- Description: Three inpatient admissions of the demo patient, to see the patient portal's inpatient list.
--              Resolves actual health_record and doctor IDs dynamically so it succeeds on both fresh (NV-26-0002 /
--              HSSK-26-0001) and legacy (stf_doctor_001 / rec_pat_001) databases.
-- ==============================================================================

INSERT INTO inpatient_record (inpatient_id, record_id, admission_date_time, discharge_date_time,
                              admitting_department_code, admission_diagnosis, status, attending_doctor_id,
                              discharge_conclusion, follow_up_instructions, locked_at, icd10_code)
SELECT
    v.inpatient_id,
    hr.record_id,
    v.admission_dt,
    v.discharge_dt,
    'DEP_INPATIENT',
    v.diagnosis,
    v.status,
    doc.staff_id,
    v.conclusion,
    v.instructions,
    v.locked_dt,
    v.icd10_code
FROM (
    VALUES
        ('BA-26-0041', TIMESTAMPTZ '2026-08-12 09:00:00+07', TIMESTAMPTZ '2026-08-18 10:30:00+07',
         'Viêm phổi, không xác định tác nhân', 'DISCHARGED',
         'Viêm phổi cộng đồng đã điều trị ổn định. Tình trạng ra viện: ổn định, tiếp tục uống thuốc theo đơn.',
         'Tái khám sau 2 tuần; uống đủ liều kháng sinh.', TIMESTAMPTZ '2026-08-18 11:00:00+07', 'J18'),
        ('BA-26-0020', TIMESTAMPTZ '2026-03-03 14:00:00+07', TIMESTAMPTZ '2026-03-07 09:00:00+07',
         'Sốt xuất huyết Dengue', 'DISCHARGED',
         'Tình trạng ra viện: đỡ, hẹn tái khám sau 2 tuần.',
         'Nghỉ ngơi, uống nhiều nước.', TIMESTAMPTZ '2026-03-07 10:00:00+07', NULL),
        ('BA-26-0058', TIMESTAMPTZ '2026-11-15 08:30:00+07', NULL,
         'Viêm phổi, không xác định tác nhân', 'UNDER_TREATMENT',
         NULL, NULL, NULL, 'J18')
) AS v(inpatient_id, admission_dt, discharge_dt, diagnosis, status, conclusion, instructions, locked_dt, icd10_code)
JOIN patient p ON p.user_id = 'usr_patient_001'
JOIN health_record hr ON hr.patient_id = p.patient_id
JOIN medical_staff doc ON doc.account_id = 'usr_doctor_001'
ON CONFLICT DO NOTHING;

INSERT INTO code_sequence (sequence_key, last_value)
VALUES ('BA-26', 58)
ON CONFLICT (sequence_key) DO UPDATE
    SET last_value = GREATEST(code_sequence.last_value, EXCLUDED.last_value);
