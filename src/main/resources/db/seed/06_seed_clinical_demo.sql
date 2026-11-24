-- ==============================================================================
-- HPMS Seed Data: 06_seed_clinical_demo.sql
-- Description: A completed outpatient visit of the demo patient (pat_001) with its prescription and its paraclinical
--              results, plus the medicines it needs, to see the patient portal's visit history, the chronic disease on
--              the profile and the medicines taken now.
-- Scope: visit PK-26-0128 (final diagnosis I10, which is a chronic disease), the prescription DT-26-0001
--        (Amlodipine 5mg for 30 days) and two completed services (a blood count and a chest X-ray, with no file).
-- The visit is dated five days before the script runs, so the 30-day course is still running whenever it is loaded.
-- Run after 01_seed_departments.sql, 02_seed_role_accounts.sql, 03_seed_paraclinical_services.sql and
-- 04_seed_icd10_diagnoses.sql. Safe to run more than once: the visit is written once.
-- ==============================================================================

-- I10 is not among the 500 categories of 04_seed_icd10_diagnoses.sql, and the demo visit is diagnosed with it.
INSERT INTO icd10_diagnosis (icd10_code, disease_name_vi, disease_name_en, specialty_group, is_chronic_disease, is_active)
VALUES ('I10', 'Bệnh tăng huyết áp vô căn (nguyên phát)', 'Essential (primary) hypertension',
        'Bệnh hệ tuần hoàn (Tim mạch)', TRUE, TRUE)
ON CONFLICT (icd10_code) DO NOTHING;

INSERT INTO medication (medication_id, commercial_name, active_ingredient, dosage_strength, unit_of_measure,
                        administration_route, medication_code, dosage_form, is_active)
VALUES
    ('med_amlodipine_5', 'Amlodipine', 'Amlodipine besylate', '5mg', 'Viên', 'ORAL', 'THU-AMLO-5', 'Viên nén', TRUE),
    ('med_losartan_50', 'Losartan', 'Losartan potassium', '50mg', 'Viên', 'ORAL', 'THU-LOSA-50', 'Viên nén', TRUE),
    ('med_paracetamol_500', 'Paracetamol', 'Paracetamol', '500mg', 'Viên', 'ORAL', 'THU-PARA-500', 'Viên nén', TRUE)
ON CONFLICT (medication_id) DO NOTHING;

-- A prescription or an order cannot be added to a completed visit, so the visit is written open, filled, and then
-- completed. Once it is completed, a second run finds it and writes nothing.
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM clinical_encounter WHERE encounter_id = 'PK-26-0128') THEN
        INSERT INTO clinical_encounter (encounter_id, patient_id, record_id, doctor_id, exam_date_time, chief_complaint,
                                        clinical_symptoms, final_icd10_code, treatment_conclusion, status)
        VALUES ('PK-26-0128', 'pat_001', 'rec_pat_001', 'stf_doctor_001', now() - INTERVAL '5 days',
                'Đau đầu, chóng mặt', 'Đau đầu vùng chẩm, huyết áp 160/100 mmHg, không sốt', 'I10',
                'Bệnh nhân tuân thủ phác đồ thuốc, hạn chế ăn mặn, tái khám sau 30 ngày.', 'IN_PROGRESS');

        INSERT INTO prescription (prescription_id, encounter_id, doctor_id, prescribed_date_time, doctor_instructions,
                                  status, prescription_code)
        VALUES ('DT-26-0001', 'PK-26-0128', 'stf_doctor_001', now() - INTERVAL '5 days',
                'Hạn chế ăn mặn. Không tự ý ngừng thuốc.', 'LOCKED', 'DT-26-0001');

        INSERT INTO prescription_detail (detail_id, prescription_id, medication_id, quantity, dosage_instructions,
                                         usage_frequency, duration_days)
        VALUES ('DT-26-0001-1', 'DT-26-0001', 'med_amlodipine_5', 30, 'Uống vào buổi sáng sau ăn', '1 viên/ngày', 30);

        INSERT INTO paraclinical_order (order_id, encounter_id, order_date_time, provisional_diagnosis, overall_status,
                                        ordered_by, acknowledged_at, acknowledged_by)
        VALUES ('CLS-26-0128', 'PK-26-0128', now() - INTERVAL '5 days', 'Tăng huyết áp', 'COMPLETED',
                'stf_doctor_001', now() - INTERVAL '5 days', 'stf_doctor_001');

        INSERT INTO paraclinical_order_detail (detail_id, order_id, service_code, service_type, quantitative_result,
                                               qualitative_conclusion, detail_status, completed_time, technician_id)
        VALUES ('CTCLS-26-0128-1', 'CLS-26-0128', 'XN-CBC', 'LABORATORY', 'Bạch cầu 6.8 G/L, huyết sắc tố 14.2 g/dL',
                'Công thức máu trong giới hạn bình thường', 'COMPLETED', now() - INTERVAL '5 days', 'stf_tech_001'),
               ('CTCLS-26-0128-2', 'CLS-26-0128', 'CDHA-XQ-NGUC', 'IMAGING', NULL,
                'Phổi không thấy tổn thương, bóng tim không to', 'COMPLETED', now() - INTERVAL '5 days',
                'stf_tech_001');

        UPDATE clinical_encounter
           SET status = 'COMPLETED', is_locked = TRUE, completion_time = now() - INTERVAL '5 days' + INTERVAL '1 hour',
               locked_at = now() - INTERVAL '5 days' + INTERVAL '1 hour', locked_by = 'stf_doctor_001'
         WHERE encounter_id = 'PK-26-0128';
    END IF;
END $$;
