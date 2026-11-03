-- ==============================================================================
-- Migration V20261103140100: PII Blind Indexes & Pre-Masked Display Columns
-- ==============================================================================
-- PII columns now hold randomized AES-GCM ciphertext, so equality lookups and UNIQUE
-- checks move to HMAC-SHA256 blind-index columns (hex, 64 chars) computed with a
-- dedicated secret key. *_masked columns hold the display value (first 3 / last 3
-- digits kept) written at save time so list endpoints never decrypt.
-- All new columns are nullable: existing rows are backfilled by the application.
-- ==============================================================================

-- 1. Patient: blind indexes
ALTER TABLE patient ADD COLUMN citizen_id_hash              VARCHAR(64);
ALTER TABLE patient ADD COLUMN phone_number_hash            VARCHAR(64);
ALTER TABLE patient ADD COLUMN health_insurance_number_hash VARCHAR(64);

-- 2. Patient: masked display values (SRS REQ-ADM-05 scope: CCCD, phone, emergency phone)
ALTER TABLE patient ADD COLUMN citizen_id_masked              VARCHAR(20);
ALTER TABLE patient ADD COLUMN phone_number_masked            VARCHAR(20);
ALTER TABLE patient ADD COLUMN emergency_contact_phone_masked VARCHAR(20);

-- 3. Medical staff: blind indexes and masked values
ALTER TABLE medical_staff ADD COLUMN citizen_id_hash        VARCHAR(64);
ALTER TABLE medical_staff ADD COLUMN phone_number_hash      VARCHAR(64);
ALTER TABLE medical_staff ADD COLUMN citizen_id_masked      VARCHAR(20);
ALTER TABLE medical_staff ADD COLUMN phone_number_masked    VARCHAR(20);

-- 4. Uniqueness now lives on the hashes (randomized ciphertext can never collide).
--    Patients may share a phone number; staff may not (UC-AUTH-06 duplicate check).
ALTER TABLE patient ADD CONSTRAINT uq_patient_citizen_id_hash   UNIQUE (citizen_id_hash);
ALTER TABLE patient ADD CONSTRAINT uq_patient_insurance_hash    UNIQUE (health_insurance_number_hash);
ALTER TABLE medical_staff ADD CONSTRAINT uq_staff_citizen_id_hash UNIQUE (citizen_id_hash);
ALTER TABLE medical_staff ADD CONSTRAINT uq_staff_phone_hash      UNIQUE (phone_number_hash);
CREATE INDEX idx_patient_phone_hash ON patient(phone_number_hash);

-- 5. Retire the UNIQUE constraints and plain indexes on the ciphertext columns.
--    IF EXISTS keeps this portable: PostgreSQL names these <table>_<column>_key,
--    while the in-memory H2 test database generates different names.
ALTER TABLE patient DROP CONSTRAINT IF EXISTS patient_citizen_id_key;
ALTER TABLE patient DROP CONSTRAINT IF EXISTS patient_health_insurance_number_key;
ALTER TABLE medical_staff DROP CONSTRAINT IF EXISTS medical_staff_citizen_id_key;
DROP INDEX IF EXISTS idx_patient_citizen_id;
DROP INDEX IF EXISTS idx_patient_insurance;
