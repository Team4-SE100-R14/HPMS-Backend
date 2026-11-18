-- ==============================================================================
-- Migration V20261118090000: Encounter state machine integrity and idempotent addenda
-- ==============================================================================
-- 1. The outpatient encounter follows the PhieuKham state machine (HPMS-7. State Machine Diagram):
--
--        WAITING -> IN_PROGRESS <-> AWAITING_LAB,   IN_PROGRESS -> COMPLETED
--
--    COMPLETED is reached only from IN_PROGRESS (the doctor reads the lab results, then signs off), with one
--    exception: the 24-hour auto-lock (REQ-EXAM-06) closes an encounter from any open state and says so in
--    closure_note. The lock flag always mirrors the status, and a completed encounter always carries its stamps.
-- 2. Work can no longer be added to a locked encounter: a prescription or a paraclinical order is refused once the
--    encounter is locked, and an addendum is refused until it is. The triggers read the encounter row FOR SHARE, so
--    they wait for a sign-off in progress and then see its result; the sign-off takes the row FOR UPDATE and so waits
--    for inserts in progress and then sees them. That is what makes "no open work at sign-off" hold under concurrency.
-- 3. An addendum carries the client's idempotency key and a fingerprint of its content, so a retried request cannot
--    create a second addendum.

ALTER TABLE clinical_encounter
    ADD CONSTRAINT chk_encounter_lock_matches_status CHECK (is_locked = (status = 'COMPLETED')),
    ADD CONSTRAINT chk_encounter_completed_stamped
        CHECK (status <> 'COMPLETED' OR (completion_time IS NOT NULL AND locked_at IS NOT NULL));

CREATE OR REPLACE FUNCTION enforce_encounter_status_transition() RETURNS trigger AS $$
BEGIN
    IF NEW.status IS NOT DISTINCT FROM OLD.status THEN
        RETURN NEW;
    END IF;
    IF (OLD.status = 'WAITING'      AND NEW.status = 'IN_PROGRESS')
    OR (OLD.status = 'IN_PROGRESS'  AND NEW.status IN ('AWAITING_LAB', 'COMPLETED'))
    OR (OLD.status = 'AWAITING_LAB' AND NEW.status = 'IN_PROGRESS')
    OR (NEW.status = 'COMPLETED'    AND NEW.closure_note = 'AUTO_LOCKED_24H_INACTIVITY') THEN
        RETURN NEW;
    END IF;
    RAISE EXCEPTION 'clinical_encounter %: status cannot change from % to %', OLD.encounter_id, OLD.status, NEW.status
        USING ERRCODE = 'integrity_constraint_violation';
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_clinical_encounter_status_transition
    BEFORE UPDATE OF status ON clinical_encounter
    FOR EACH ROW EXECUTE FUNCTION enforce_encounter_status_transition();

CREATE OR REPLACE FUNCTION require_unlocked_encounter() RETURNS trigger AS $$
DECLARE
    locked BOOLEAN;
BEGIN
    SELECT is_locked INTO locked FROM clinical_encounter WHERE encounter_id = NEW.encounter_id FOR SHARE;
    IF locked THEN
        RAISE EXCEPTION 'clinical_encounter % is locked: nothing can be added to it, only an addendum', NEW.encounter_id
            USING ERRCODE = 'integrity_constraint_violation';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_prescription_encounter_unlocked
    BEFORE INSERT ON prescription
    FOR EACH ROW EXECUTE FUNCTION require_unlocked_encounter();

CREATE TRIGGER trg_paraclinical_order_encounter_unlocked
    BEFORE INSERT ON paraclinical_order
    FOR EACH ROW EXECUTE FUNCTION require_unlocked_encounter();

CREATE OR REPLACE FUNCTION require_locked_encounter() RETURNS trigger AS $$
DECLARE
    locked BOOLEAN;
BEGIN
    SELECT is_locked INTO locked FROM clinical_encounter WHERE encounter_id = NEW.encounter_id FOR SHARE;
    IF locked IS DISTINCT FROM TRUE THEN
        RAISE EXCEPTION 'clinical_encounter % is not locked: an addendum can only follow a sign-off', NEW.encounter_id
            USING ERRCODE = 'integrity_constraint_violation';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_clinical_addendum_encounter_locked
    BEFORE INSERT ON clinical_addendum
    FOR EACH ROW EXECUTE FUNCTION require_locked_encounter();

ALTER TABLE clinical_addendum
    ADD COLUMN idempotency_key     VARCHAR(64),
    ADD COLUMN request_fingerprint VARCHAR(64);

-- One addendum per key and author on an encounter; older rows have no key and are left out of the index.
CREATE UNIQUE INDEX ux_addendum_idempotency
    ON clinical_addendum (encounter_id, created_by_doctor_id, idempotency_key)
    WHERE idempotency_key IS NOT NULL;
