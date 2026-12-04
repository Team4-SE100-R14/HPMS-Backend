-- ==============================================================================
-- Migration V20261128090000: Integrity of electronic prescriptions (UC-PRES-04.1 to 04.7)
-- ==============================================================================
--   * The text of a line is 2 to 255 characters in the use cases; the route and the usage were narrower here
--     (50 and 100), so a text the doctor may legally write would have been refused by the database.
--   * One draft at a time per encounter, and one replacement that is not cancelled per prescription: the rules of
--     "single effective prescription" and "one pending replacement" hold even when two requests race.
--   * A locked prescription is legally immutable (REQ-PRES-06), and so is a cancelled one: the application refuses to
--     change them, and these triggers make the database refuse too, so a bug, a script or a manual UPDATE cannot
--     rewrite them. A line of a locked or cancelled prescription cannot be changed or removed either. (A line can still
--     be inserted: the application never does it, and tests and tools write whole prescriptions in one go.)
--   * A prescription can only be locked after its safety check was recorded, and that record is append-only
--     (REQ-PRES-06): the direct jump from draft to locked is impossible, not only forbidden.
--
-- TRUNCATE is not covered (row-level triggers do not fire on it); tests rely on that to reset the database.
-- ==============================================================================

ALTER TABLE prescription_detail ALTER COLUMN administration_route TYPE VARCHAR(255);
ALTER TABLE prescription_detail ALTER COLUMN usage_frequency TYPE VARCHAR(255);

CREATE UNIQUE INDEX uq_prescription_one_draft_per_encounter
    ON prescription(encounter_id) WHERE status = 'DRAFT';

CREATE UNIQUE INDEX uq_prescription_one_pending_replacement
    ON prescription(parent_prescription_id)
    WHERE parent_prescription_id IS NOT NULL AND status <> 'CANCELLED';

CREATE UNIQUE INDEX uq_drug_interaction_pair
    ON drug_interaction (LEAST(lower(ingredient_a), lower(ingredient_b)),
                         GREATEST(lower(ingredient_a), lower(ingredient_b)));

-- A locked or a cancelled prescription never changes and is never deleted.
CREATE OR REPLACE FUNCTION reject_final_prescription_change() RETURNS trigger AS $$
BEGIN
    IF OLD.status IN ('LOCKED', 'CANCELLED') THEN
        RAISE EXCEPTION 'prescription % is % and cannot be changed or deleted', OLD.prescription_id, OLD.status
            USING ERRCODE = 'integrity_constraint_violation';
    END IF;
    IF TG_OP = 'DELETE' THEN
        RETURN OLD;
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_prescription_final
    BEFORE UPDATE OR DELETE ON prescription
    FOR EACH ROW EXECUTE FUNCTION reject_final_prescription_change();

-- The lines of a locked or a cancelled prescription cannot be changed or removed.
CREATE OR REPLACE FUNCTION reject_final_prescription_detail_change() RETURNS trigger AS $$
DECLARE
    parent_status VARCHAR(30);
BEGIN
    SELECT status INTO parent_status FROM prescription WHERE prescription_id = OLD.prescription_id;
    IF parent_status IN ('LOCKED', 'CANCELLED') THEN
        RAISE EXCEPTION 'a line of prescription % cannot be changed or deleted: it is %', OLD.prescription_id,
            parent_status USING ERRCODE = 'integrity_constraint_violation';
    END IF;
    IF TG_OP = 'DELETE' THEN
        RETURN OLD;
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_prescription_detail_final
    BEFORE UPDATE OR DELETE ON prescription_detail
    FOR EACH ROW EXECUTE FUNCTION reject_final_prescription_detail_change();

-- A prescription is locked only once its safety check has been recorded after the latest draft edit and did not block it.
CREATE OR REPLACE FUNCTION require_safety_check_before_lock() RETURNS trigger AS $$
BEGIN
    IF NEW.status = 'LOCKED' AND OLD.status IS DISTINCT FROM 'LOCKED' THEN
        IF NOT EXISTS (SELECT 1 FROM medication_safety_check
                       WHERE prescription_id = NEW.prescription_id
                         AND system_decision <> 'BLOCK'
                         AND evaluation_date_time >= OLD.updated_at) THEN
            RAISE EXCEPTION 'prescription % cannot be locked: it has no valid safety check for the current draft', NEW.prescription_id
                USING ERRCODE = 'integrity_constraint_violation';
        END IF;
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_prescription_lock_needs_safety_check
    BEFORE UPDATE OF status ON prescription
    FOR EACH ROW EXECUTE FUNCTION require_safety_check_before_lock();

-- The safety check record is append-only.
CREATE OR REPLACE FUNCTION reject_safety_check_change() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'medication_safety_check % is append-only: it cannot be changed or deleted', OLD.check_id
        USING ERRCODE = 'integrity_constraint_violation';
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_safety_check_append_only
    BEFORE UPDATE OR DELETE ON medication_safety_check
    FOR EACH ROW EXECUTE FUNCTION reject_safety_check_change();
