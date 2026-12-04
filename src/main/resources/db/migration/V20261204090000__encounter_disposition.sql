-- ==============================================================================
-- Migration V20261204090000: Outcome (KetLuanDieuTri) of an outpatient encounter, for UC-REPORT-01A
-- ==============================================================================
--   treatment_conclusion is free text, so a report cannot tell a visit that ended with a prescription from one
--   that ended with an admission or a transfer. disposition is that classification, set at sign-off.
--   It stays NULL for encounters signed before this migration (a locked row cannot be updated, so there is no
--   backfill) and for those the 24-hour auto-lock closed; the report counts them as unclassified.
-- ==============================================================================

ALTER TABLE clinical_encounter ADD COLUMN disposition VARCHAR(30);

ALTER TABLE clinical_encounter ADD CONSTRAINT chk_encounter_disposition
    CHECK (disposition IS NULL OR disposition IN ('OUTPATIENT_COMPLETED', 'INPATIENT_ADMISSION', 'TRANSFER_OUT'));
