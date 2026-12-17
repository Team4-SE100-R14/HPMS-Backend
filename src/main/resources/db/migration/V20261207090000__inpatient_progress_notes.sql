-- ==============================================================================
-- Migration V20261207090000: Progress notes of an inpatient record
-- ==============================================================================
--   A doctor in charge of a patient under treatment charts the daily course of the illness. This migration prepares
--   inpatient_progress_note for that:
--     * assessment and examination_findings sit beside clinical_narrative; the adjustments of the treatment go to the
--       existing care_instructions column;
--     * idempotency_key and request_fingerprint let a repeated request be answered with the note the first one
--       created; a key is unique within one inpatient record;
--     * a note is never changed or deleted, and is only added while the record is UNDER_TREATMENT, so a record that
--       is waiting for a bed or was discharged takes no note whatever the code does;
--     * the history of a record (newest first) has its own index.
--   The narrative and the other texts keep to their limits at the database too. The limits are added NOT VALID so that
--   notes written before them are not checked again; every new row is.
--   TRUNCATE is not covered (row-level triggers do not fire on it); tests rely on that to reset the database.
-- ==============================================================================

ALTER TABLE inpatient_progress_note
    ADD COLUMN assessment           VARCHAR(2000),
    ADD COLUMN examination_findings VARCHAR(2000),
    ADD COLUMN idempotency_key      VARCHAR(64),
    ADD COLUMN request_fingerprint  VARCHAR(64);

ALTER TABLE inpatient_progress_note
    -- a key is only ever stored with the fingerprint of the request it came with
    ADD CONSTRAINT chk_progress_note_idempotency_pair
        CHECK ((idempotency_key IS NULL) = (request_fingerprint IS NULL)),
    ADD CONSTRAINT chk_progress_note_narrative_length
        CHECK (char_length(btrim(clinical_narrative)) BETWEEN 10 AND 2000) NOT VALID,
    ADD CONSTRAINT chk_progress_note_adjustments_length
        CHECK (care_instructions IS NULL OR char_length(care_instructions) <= 2000) NOT VALID;

CREATE UNIQUE INDEX uq_progress_note_idempotency
    ON inpatient_progress_note (inpatient_id, idempotency_key)
    WHERE idempotency_key IS NOT NULL;

CREATE INDEX idx_progress_note_history
    ON inpatient_progress_note (inpatient_id, note_date_time DESC, note_id DESC);

CREATE OR REPLACE FUNCTION reject_progress_note_change() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'inpatient_progress_note % is append-only and cannot be changed or deleted', OLD.note_id
        USING ERRCODE = 'integrity_constraint_violation';
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_progress_note_append_only
    BEFORE UPDATE OR DELETE ON inpatient_progress_note
    FOR EACH ROW EXECUTE FUNCTION reject_progress_note_change();

CREATE OR REPLACE FUNCTION require_record_under_treatment_for_note() RETURNS trigger AS $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM inpatient_record
                   WHERE inpatient_id = NEW.inpatient_id AND status = 'UNDER_TREATMENT') THEN
        RAISE EXCEPTION 'inpatient_record % is not under treatment and takes no progress note', NEW.inpatient_id
            USING ERRCODE = 'integrity_constraint_violation';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_progress_note_requires_treatment
    BEFORE INSERT ON inpatient_progress_note
    FOR EACH ROW EXECUTE FUNCTION require_record_under_treatment_for_note();
