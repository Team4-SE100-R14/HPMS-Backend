-- ==============================================================================
-- Migration V20261103130000: Expand PII Column Sizes for Two-Way KMS Encryption
-- ==============================================================================
-- Expands patient and medical staff identity / contact fields to VARCHAR(500)
-- to accommodate Base64-encoded KMS/AES ciphertexts.
-- ==============================================================================

-- 1. Patient PII fields
ALTER TABLE patient ALTER COLUMN citizen_id TYPE VARCHAR(500);
ALTER TABLE patient ALTER COLUMN phone_number TYPE VARCHAR(500);
ALTER TABLE patient ALTER COLUMN health_insurance_number TYPE VARCHAR(500);
ALTER TABLE patient ALTER COLUMN emergency_contact_phone TYPE VARCHAR(500);

-- 2. Medical Staff PII fields
ALTER TABLE medical_staff ALTER COLUMN citizen_id TYPE VARCHAR(500);
ALTER TABLE medical_staff ALTER COLUMN phone_number TYPE VARCHAR(500);
