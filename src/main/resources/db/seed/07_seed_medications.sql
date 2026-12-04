-- ==============================================================================
-- Seed 06: Medication Formulary Catalog (Danh mục thuốc & Dược phẩm chuẩn hóa)
-- 50 essential hospital medications across common therapeutic categories.
-- Active ingredients are standardized INN names for deterministic safety checks.
-- ==============================================================================

BEGIN;

INSERT INTO medication (
    medication_id, commercial_name, active_ingredient, dosage_strength,
    unit_of_measure, administration_route, medication_code, dosage_form, is_active
) VALUES
    -- Analgesics & Antipyretics (Giảm đau, hạ sốt, kháng viêm NSAIDs)
    ('TH-0001', 'Panadol Extra', 'Paracetamol', '500mg', 'viên', 'Đường uống', 'MED-PARA-500', 'Viên nén', TRUE),
    ('TH-0002', 'Efferalgan 500mg', 'Paracetamol', '500mg', 'viên', 'Đường uống', 'MED-EFFE-500', 'Viên sủi', TRUE),
    ('TH-0003', 'Paracetamol Kabi 10mg/ml', 'Paracetamol', '1000mg/100ml', 'chai', 'Tiêm truyền tĩnh mạch', 'MED-PARA-IV', 'Dung dịch tiêm truyền', TRUE),
    ('TH-0004', 'Aspirin 81mg', 'Aspirin', '81mg', 'viên', 'Đường uống', 'MED-ASPI-81', 'Viên bao tan trong ruột', TRUE),
    ('TH-0005', 'Aspirin pH8 500mg', 'Aspirin', '500mg', 'viên', 'Đường uống', 'MED-ASPI-500', 'Viên bao phim', TRUE),
    ('TH-0006', 'Ibuprofen 400mg', 'Ibuprofen', '400mg', 'viên', 'Đường uống', 'MED-IBUP-400', 'Viên nén bao phim', TRUE),
    ('TH-0007', 'Gofen 400', 'Ibuprofen', '400mg', 'viên', 'Đường uống', 'MED-IBUP-GOF', 'Viên nang mềm', TRUE),
    ('TH-0008', 'Celebrex 200mg', 'Celecoxib', '200mg', 'viên', 'Đường uống', 'MED-CELE-200', 'Viên nang cứng', TRUE),
    ('TH-0009', 'Voltaren 75mg/3ml', 'Diclofenac', '75mg/3ml', 'ống', 'Tiêm bắp', 'MED-DICL-75', 'Dung dịch tiêm', TRUE),
    ('TH-0010', 'Meloxicam 7.5mg', 'Meloxicam', '7.5mg', 'viên', 'Đường uống', 'MED-MELO-7.5', 'Viên nén', TRUE),

    -- Antibiotics & Anti-infectives (Kháng sinh & kháng khuẩn)
    ('TH-0011', 'Augmentin 1g', 'Amoxicillin', '1000mg', 'gói', 'Đường uống', 'MED-AUGM-1G', 'Bột pha hỗn dịch uống', TRUE),
    ('TH-0012', 'Amoxicillin 500mg', 'Amoxicillin', '500mg', 'viên', 'Đường uống', 'MED-AMOX-500', 'Viên nang cứng', TRUE),
    ('TH-0013', 'Penicillin V Kali 1.000.000 IU', 'Penicillin', '1000000 IU', 'viên', 'Đường uống', 'MED-PENI-1M', 'Viên nén', TRUE),
    ('TH-0014', 'Cefixim 200mg', 'Cefixime', '200mg', 'viên', 'Đường uống', 'MED-CEFI-200', 'Viên nang cứng', TRUE),
    ('TH-0015', 'Zithromax 500mg', 'Azithromycin', '500mg', 'viên', 'Đường uống', 'MED-AZIT-500', 'Viên nén bao phim', TRUE),
    ('TH-0016', 'Ciprofloxacin 500mg', 'Ciprofloxacin', '500mg', 'viên', 'Đường uống', 'MED-CIPR-500', 'Viên nén bao phim', TRUE),
    ('TH-0017', 'Klamentin 875/125', 'Amoxicillin', '875mg', 'viên', 'Đường uống', 'MED-KLAM-875', 'Viên nén bao phim', TRUE),
    ('TH-0018', 'Levofloxacin 500mg/100ml', 'Levofloxacin', '500mg/100ml', 'chai', 'Tiêm truyền tĩnh mạch', 'MED-LEVO-IV', 'Dung dịch tiêm truyền', TRUE),
    ('TH-0019', 'Bactrim 480mg', 'Sulfamethoxazole', '480mg', 'viên', 'Đường uống', 'MED-BACT-480', 'Viên nén', TRUE),

    -- Cardiovascular & Anticoagulants (Tim mạch, Huyết áp & Chống đông)
    ('TH-0020', 'Coumadin 5mg', 'Warfarin', '5mg', 'viên', 'Đường uống', 'MED-WARF-5', 'Viên nén', TRUE),
    ('TH-0021', 'Sintrom 4mg', 'Acenocoumarol', '4mg', 'viên', 'Đường uống', 'MED-ACEN-4', 'Viên nén bẻ được', TRUE),
    ('TH-0022', 'Plavix 75mg', 'Clopidogrel', '75mg', 'viên', 'Đường uống', 'MED-CLOP-75', 'Viên nén bao phim', TRUE),
    ('TH-0023', 'Amlor 5mg', 'Amlodipine', '5mg', 'viên', 'Đường uống', 'MED-AMLO-5', 'Viên nang cứng', TRUE),
    ('TH-0024', 'Betaloc ZOK 50mg', 'Metoprolol', '50mg', 'viên', 'Đường uống', 'MED-METO-50', 'Viên nén giải phóng kéo dài', TRUE),
    ('TH-0025', 'Concor 5mg', 'Bisoprolol', '5mg', 'viên', 'Đường uống', 'MED-BISO-5', 'Viên nén bao phim', TRUE),
    ('TH-0026', 'Micardis 40mg', 'Telmisartan', '40mg', 'viên', 'Đường uống', 'MED-TELM-40', 'Viên nén', TRUE),
    ('TH-0027', 'Lipitor 20mg', 'Atorvastatin', '20mg', 'viên', 'Đường uống', 'MED-ATOR-20', 'Viên nén bao phim', TRUE),
    ('TH-0028', 'Zocor 20mg', 'Simvastatin', '20mg', 'viên', 'Đường uống', 'MED-SIMV-20', 'Viên nén bao phim', TRUE),
    ('TH-0029', 'Cordarone 200mg', 'Amiodarone', '200mg', 'viên', 'Đường uống', 'MED-AMIO-200', 'Viên nén', TRUE),
    ('TH-0030', 'Digoxin 0.25mg', 'Digoxin', '0.25mg', 'viên', 'Đường uống', 'MED-DIGO-0.25', 'Viên nén', TRUE),

    -- Gastrointestinal & Acid Suppression (Tiêu hóa, Dạ dày)
    ('TH-0031', 'Nexium 40mg', 'Esomeprazole', '40mg', 'viên', 'Đường uống', 'MED-ESOM-40', 'Viên nén kháng dịch dạ dày', TRUE),
    ('TH-0032', 'Losec 20mg', 'Omeprazole', '20mg', 'viên', 'Đường uống', 'MED-OMEP-20', 'Viên nang kháng dịch dạ dày', TRUE),
    ('TH-0033', 'Pantoloc 40mg', 'Pantoprazole', '40mg', 'viên', 'Đường uống', 'MED-PANT-40', 'Viên nén bao tan trong ruột', TRUE),
    ('TH-0034', 'Gastrofil 1g', 'Sucralfate', '1000mg', 'gói', 'Đường uống', 'MED-SUCR-1G', 'Hỗn dịch uống', TRUE),

    -- Endocrine & Diabetes (Nội tiết & Tiểu đường)
    ('TH-0035', 'Glucophage 500mg', 'Metformin', '500mg', 'viên', 'Đường uống', 'MED-METF-500', 'Viên nén bao phim', TRUE),
    ('TH-0036', 'Glucophage XR 1000mg', 'Metformin', '1000mg', 'viên', 'Đường uống', 'MED-METF-1000', 'Viên nén phóng thích kéo dài', TRUE),
    ('TH-0037', 'Diamicron MR 60mg', 'Gliclazide', '60mg', 'viên', 'Đường uống', 'MED-GLIC-60', 'Viên nén phóng thích biến đổi', TRUE),
    ('TH-0038', 'Januvia 100mg', 'Sitagliptin', '100mg', 'viên', 'Đường uống', 'MED-SITA-100', 'Viên nén bao phim', TRUE),
    ('TH-0039', 'Mixtard 30 FlexPen 100 IU/ml', 'Insulin', '100 IU/ml', 'bút tiêm', 'Tiêm dưới da', 'MED-INSU-PEN', 'Hỗn dịch tiêm', TRUE),

    -- Respiratory, Antihistamines & Corticosteroids (Hô hấp, Dị ứng, Kháng viêm Corticoid)
    ('TH-0040', 'Medrol 16mg', 'Methylprednisolone', '16mg', 'viên', 'Đường uống', 'MED-METH-16', 'Viên nén', TRUE),
    ('TH-0041', 'Solu-Medrol 40mg', 'Methylprednisolone', '40mg', 'lọ', 'Tiêm tĩnh mạch', 'MED-SOLU-40', 'Bột đông khô pha tiêm', TRUE),
    ('TH-0042', 'Ventolin Inhaler 100mcg', 'Salbutamol', '100mcg/liều', 'bình xịt', 'Hít qua miệng', 'MED-SALB-INH', 'Hỗn dịch xịt định liều', TRUE),
    ('TH-0043', 'Singulair 10mg', 'Montelukast', '10mg', 'viên', 'Đường uống', 'MED-MONT-10', 'Viên nén bao phim', TRUE),
    ('TH-0044', 'Telfast HD 180mg', 'Fexofenadine', '180mg', 'viên', 'Đường uống', 'MED-FEXO-180', 'Viên nén bao phim', TRUE),
    ('TH-0045', 'Clarityne 10mg', 'Loratadine', '10mg', 'viên', 'Đường uống', 'MED-LORA-10', 'Viên nén', TRUE),

    -- Central Nervous System & Psychiatric (Thần kinh & Tâm thần)
    ('TH-0046', 'Sertraline 50mg', 'Sertraline', '50mg', 'viên', 'Đường uống', 'MED-SERT-50', 'Viên nén bao phim', TRUE),
    ('TH-0047', 'Fluoxetine 20mg', 'Fluoxetine', '20mg', 'viên', 'Đường uống', 'MED-FLUO-20', 'Viên nang cứng', TRUE),
    ('TH-0048', 'Tramadol 50mg', 'Tramadol', '50mg', 'viên', 'Đường uống', 'MED-TRAM-50', 'Viên nang cứng', TRUE),
    ('TH-0049', 'Gabapentin 300mg', 'Gabapentin', '300mg', 'viên', 'Đường uống', 'MED-GABA-300', 'Viên nang cứng', TRUE),
    ('TH-0050', 'Seduxen 5mg', 'Diazepam', '5mg', 'viên', 'Đường uống', 'MED-DIAZ-5', 'Viên nén', TRUE)
ON CONFLICT (medication_id) DO UPDATE SET
    commercial_name = EXCLUDED.commercial_name,
    active_ingredient = EXCLUDED.active_ingredient,
    dosage_strength = EXCLUDED.dosage_strength,
    unit_of_measure = EXCLUDED.unit_of_measure,
    administration_route = EXCLUDED.administration_route,
    medication_code = EXCLUDED.medication_code,
    dosage_form = EXCLUDED.dosage_form,
    is_active = EXCLUDED.is_active,
    updated_at = CURRENT_TIMESTAMP;

COMMIT;
