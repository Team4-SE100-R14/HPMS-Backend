-- ==============================================================================
-- Migration V20261113090000: No PII In The Clear
-- ==============================================================================
-- 1. Addresses are now encrypted by the application (AES-256-GCM, entity converter), so the column must hold
--    ciphertext: a 255-character address is about 380 characters once encrypted.
--    Existing addresses are encrypted by the startup backfill (PII_BACKFILL_ON_STARTUP=true).
-- 2. The partly hidden copies of the CCCD and phone numbers (first and last three digits) were stored in the clear,
--    which is PII too. They are no longer stored: the application derives them from the decrypted value when it
--    shows them.
-- ==============================================================================

ALTER TABLE patient       ALTER COLUMN address TYPE VARCHAR(500);
ALTER TABLE medical_staff ALTER COLUMN address TYPE VARCHAR(500);

ALTER TABLE patient DROP COLUMN citizen_id_masked;
ALTER TABLE patient DROP COLUMN phone_number_masked;
ALTER TABLE patient DROP COLUMN emergency_contact_phone_masked;

ALTER TABLE medical_staff DROP COLUMN citizen_id_masked;
ALTER TABLE medical_staff DROP COLUMN phone_number_masked;
