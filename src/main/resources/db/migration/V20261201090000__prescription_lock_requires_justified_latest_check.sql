-- ==============================================================================
-- Migration V20261201090000: The database lock rule matches the application lock rule
-- ==============================================================================
--   The trigger of V20261128090000 let a prescription be locked when ANY safety check recorded after the latest
--   draft edit was not BLOCK. The application is stricter, and the database now refuses exactly what it refuses:
--     * only the LATEST safety check counts (latest evaluation time, then highest check id, as the application
--       reads it): an older ALLOW does not cover a newer BLOCK;
--     * that check must be recorded at or after the latest draft edit;
--     * BLOCK can never be locked;
--     * WARNING needs a clinical justification of at least 5 characters once surrounding whitespace is removed.
--   A bug, a script or a manual UPDATE therefore cannot lock a prescription that the application would refuse.
-- ==============================================================================

CREATE OR REPLACE FUNCTION require_safety_check_before_lock() RETURNS trigger AS $$
DECLARE
    -- Same value as PrescriptionConstants.JUSTIFICATION_MIN_LENGTH.
    min_justification_length CONSTANT INTEGER := 5;
    latest_check RECORD;
BEGIN
    IF NEW.status = 'LOCKED' AND OLD.status IS DISTINCT FROM 'LOCKED' THEN
        SELECT system_decision, clinical_justification, evaluation_date_time
          INTO latest_check
          FROM medication_safety_check
         WHERE prescription_id = NEW.prescription_id
         ORDER BY evaluation_date_time DESC, check_id DESC
         LIMIT 1;

        IF NOT FOUND THEN
            RAISE EXCEPTION 'prescription % cannot be locked: it has no safety check', NEW.prescription_id
                USING ERRCODE = 'integrity_constraint_violation';
        END IF;
        IF OLD.updated_at IS NOT NULL AND latest_check.evaluation_date_time < OLD.updated_at THEN
            RAISE EXCEPTION 'prescription % cannot be locked: its latest safety check predates the latest draft edit',
                NEW.prescription_id USING ERRCODE = 'integrity_constraint_violation';
        END IF;
        IF latest_check.system_decision = 'BLOCK' THEN
            RAISE EXCEPTION 'prescription % cannot be locked: its latest safety check blocks it', NEW.prescription_id
                USING ERRCODE = 'integrity_constraint_violation';
        END IF;
        IF latest_check.system_decision = 'WARNING'
           AND char_length(btrim(COALESCE(latest_check.clinical_justification, ''), E' \t\r\n'))
               < min_justification_length THEN
            RAISE EXCEPTION 'prescription % cannot be locked: its latest safety check warns and has no clinical justification',
                NEW.prescription_id USING ERRCODE = 'integrity_constraint_violation';
        END IF;
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;
