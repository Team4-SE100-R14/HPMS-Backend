-- ==============================================================================
-- Migration V20261208090000: Giving a waiting patient a bed
-- ==============================================================================
--   An admission is ordered by a doctor and the patient waits for a bed; the stay in hospital starts when a nurse
--   gives the patient a bed. The two moments are kept apart:
--     * indicated_at is when the doctor ordered the admission (the waiting time is counted from it);
--     * admission_date_time is when the patient got a bed: the application leaves it null while the record waits and
--       sets it once when the bed is given; it is the date every report of stays reads;
--     * bed_usage_history records who gave and who released a bed and why a bed was changed;
--     * a patient lies in one bed at a time and a bed holds one patient at a time: the index refuses what a race
--       between two requests could let through.
-- ==============================================================================

ALTER TABLE inpatient_record ADD COLUMN indicated_at TIMESTAMP WITH TIME ZONE;

UPDATE inpatient_record SET indicated_at = admission_date_time;

ALTER TABLE inpatient_record
    ALTER COLUMN indicated_at SET NOT NULL,
    ALTER COLUMN indicated_at SET DEFAULT CURRENT_TIMESTAMP,
    ALTER COLUMN admission_date_time DROP NOT NULL;

-- A record still waiting for a bed has not been admitted to a ward yet.
UPDATE inpatient_record SET admission_date_time = NULL WHERE status = 'INITIALIZED' AND current_bed_id IS NULL;

ALTER TABLE inpatient_record
    ADD CONSTRAINT chk_inpatient_admitted_has_date CHECK (status = 'INITIALIZED' OR admission_date_time IS NOT NULL);

-- Once the bed was given the date of admission stays: it can be neither changed nor erased.
CREATE FUNCTION keep_admission_date_time() RETURNS trigger AS $$
BEGIN
    IF OLD.admission_date_time IS NOT NULL AND NEW.admission_date_time IS DISTINCT FROM OLD.admission_date_time THEN
        RAISE EXCEPTION 'admission_date_time of % cannot be changed once set', OLD.inpatient_id
            USING ERRCODE = 'check_violation';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_inpatient_keep_admission_date_time
    BEFORE UPDATE OF admission_date_time ON inpatient_record
    FOR EACH ROW EXECUTE FUNCTION keep_admission_date_time();

DROP INDEX idx_inpatient_waiting_queue;
CREATE INDEX idx_inpatient_waiting_queue
    ON inpatient_record (admitting_department_code, indicated_at)
    WHERE status = 'INITIALIZED';

ALTER TABLE bed_usage_history
    ADD COLUMN assigned_by     VARCHAR(50),
    ADD COLUMN released_by     VARCHAR(50),
    ADD COLUMN transfer_reason VARCHAR(255);

ALTER TABLE bed_usage_history
    ADD CONSTRAINT fk_bed_usage_assigned_by FOREIGN KEY (assigned_by)
        REFERENCES medical_staff (staff_id) ON DELETE SET NULL,
    ADD CONSTRAINT fk_bed_usage_released_by FOREIGN KEY (released_by)
        REFERENCES medical_staff (staff_id) ON DELETE SET NULL,
    ADD CONSTRAINT chk_bed_usage_transfer_reason
        CHECK (transfer_reason IS NULL
               OR (release_reason IS NOT DISTINCT FROM 'BED_TRANSFER' AND char_length(btrim(transfer_reason)) >= 5));

CREATE UNIQUE INDEX uq_bed_usage_one_open_per_inpatient ON bed_usage_history (inpatient_id) WHERE end_time IS NULL;
CREATE UNIQUE INDEX uq_bed_usage_one_open_per_bed       ON bed_usage_history (bed_id)       WHERE end_time IS NULL;
