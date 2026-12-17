-- ==============================================================================
-- Migration V20261209090000: Discharging an inpatient
-- ==============================================================================
--   The attending doctor closes the treatment with a conclusion, the condition of the patient at discharge and the
--   instructions for afterwards:
--     * discharge_condition holds the condition of the patient when leaving;
--     * a locked record is read-only: no update of it is accepted any more, whatever the code does.
-- ==============================================================================

ALTER TABLE inpatient_record ADD COLUMN discharge_condition TEXT;

CREATE FUNCTION reject_locked_inpatient_change() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'inpatient_record % is locked and read-only', OLD.inpatient_id
        USING ERRCODE = 'integrity_constraint_violation';
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_inpatient_locked_read_only
    BEFORE UPDATE ON inpatient_record
    FOR EACH ROW WHEN (OLD.locked_at IS NOT NULL)
    EXECUTE FUNCTION reject_locked_inpatient_change();
