-- ==============================================================================
-- Migration V20261111100000: Accent-Insensitive Patient Name Search
-- ==============================================================================
-- full_name_search holds the name in lower case without tone marks ("nguyen van a"),
-- so a receptionist can find "Nguyễn Văn A" by typing "nguyen van a". The application
-- keeps it in step with full_name; existing rows are filled by the startup backfill
-- (PII_BACKFILL_ON_STARTUP=true), because SQL cannot strip Vietnamese tone marks
-- portably. The lookup always filters on date of birth first, hence the index.
-- ==============================================================================

ALTER TABLE patient ADD COLUMN full_name_search VARCHAR(100);

CREATE INDEX idx_patient_date_of_birth ON patient(date_of_birth);
