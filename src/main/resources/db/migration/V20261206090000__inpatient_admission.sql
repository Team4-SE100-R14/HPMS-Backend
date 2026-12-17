-- ==============================================================================
-- Migration V20261206090000: Admitting a patient from an outpatient encounter
-- ==============================================================================
--   A doctor admits a patient from the encounter being examined: the encounter is signed off and an inpatient
--   record is created in the INITIALIZED state, where it waits for a bed. This migration prepares inpatient_record
--   for that:
--     * admission_diagnosis takes up to 500 characters, the length the doctor may write;
--     * source_encounter_id links a record to the encounter it was admitted from; one encounter admits at most once.
--       Records created before this migration, or by tools, have no source encounter;
--     * idempotency_key and request_fingerprint let a repeated admission request be answered with the record the
--       first one created;
--     * a patient has at most one open record (INITIALIZED or UNDER_TREATMENT): the check before an insert can race,
--       the unique index cannot;
--     * the waiting queue (records still without a bed, oldest first, per department) has its own index.
-- ==============================================================================

ALTER TABLE inpatient_record ALTER COLUMN admission_diagnosis TYPE VARCHAR(500);

ALTER TABLE inpatient_record
    ADD COLUMN source_encounter_id VARCHAR(50),
    ADD COLUMN idempotency_key     VARCHAR(64),
    ADD COLUMN request_fingerprint VARCHAR(64);

ALTER TABLE inpatient_record
    ADD CONSTRAINT fk_inpatient_source_encounter FOREIGN KEY (source_encounter_id)
        REFERENCES clinical_encounter (encounter_id) ON DELETE RESTRICT,
    ADD CONSTRAINT uq_inpatient_source_encounter UNIQUE (source_encounter_id),
    -- a key is only ever stored with the fingerprint of the request it came with
    ADD CONSTRAINT chk_inpatient_idempotency_pair
        CHECK ((idempotency_key IS NULL) = (request_fingerprint IS NULL));

CREATE UNIQUE INDEX uq_inpatient_one_open_per_record
    ON inpatient_record (record_id)
    WHERE status IN ('INITIALIZED', 'UNDER_TREATMENT');

CREATE INDEX idx_inpatient_waiting_queue
    ON inpatient_record (admitting_department_code, admission_date_time)
    WHERE status = 'INITIALIZED';
