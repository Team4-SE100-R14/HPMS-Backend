-- ==============================================================================
-- Migration V20261114100000: Database-level immutability of locked encounters and addenda
-- ==============================================================================
-- A signed-off encounter (is_locked = TRUE) is legally immutable (CON-02, SEC-DATA-01, Circular 46/2018/TT-BYT), and
-- an addendum is append-only. The application refuses to change them, and these triggers make the database refuse
-- too, so a bug, a script or a manual UPDATE cannot rewrite a signed record.
--
--   * clinical_encounter: any UPDATE or DELETE of a row that is already locked is rejected. The sign-off itself
--     (is_locked FALSE -> TRUE) is allowed because the row is not yet locked when it is updated.
--   * clinical_addendum: every UPDATE and DELETE is rejected; an addendum is locked from the moment it is saved.
--
-- TRUNCATE is not covered (row-level triggers do not fire on it); tests rely on that to reset the database.

CREATE OR REPLACE FUNCTION reject_locked_encounter_change() RETURNS trigger AS $$
BEGIN
    IF OLD.is_locked THEN
        RAISE EXCEPTION 'clinical_encounter % is locked and cannot be changed or deleted', OLD.encounter_id
            USING ERRCODE = 'integrity_constraint_violation';
    END IF;
    IF TG_OP = 'DELETE' THEN
        RETURN OLD;
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_clinical_encounter_locked
    BEFORE UPDATE OR DELETE ON clinical_encounter
    FOR EACH ROW EXECUTE FUNCTION reject_locked_encounter_change();

CREATE OR REPLACE FUNCTION reject_addendum_change() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'clinical_addendum % is append-only and cannot be changed or deleted', OLD.addendum_id
        USING ERRCODE = 'integrity_constraint_violation';
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_clinical_addendum_append_only
    BEFORE UPDATE OR DELETE ON clinical_addendum
    FOR EACH ROW EXECUTE FUNCTION reject_addendum_change();
