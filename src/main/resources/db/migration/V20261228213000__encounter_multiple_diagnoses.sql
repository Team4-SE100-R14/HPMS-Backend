-- ==============================================================================
-- Migration V20261228213000: Multiple ICD-10 Diagnoses per Clinical Encounter
-- ==============================================================================
-- Supports 1 primary diagnosis (Chẩn đoán chính) plus multiple secondary/comorbid
-- diagnoses (Chẩn đoán kèm theo) for both PRELIMINARY and FINAL stages, while
-- keeping clinical_encounter.preliminary_icd10_code and final_icd10_code synced
-- with the primary diagnosis for full backward compatibility.
-- ==============================================================================

CREATE TABLE encounter_diagnosis (
    encounter_id    VARCHAR(50) NOT NULL,
    diagnosis_stage VARCHAR(20) NOT NULL,
    icd10_code      VARCHAR(20) NOT NULL,
    is_primary      BOOLEAN     NOT NULL DEFAULT FALSE,
    display_order   INT         NOT NULL DEFAULT 0,
    PRIMARY KEY (encounter_id, diagnosis_stage, icd10_code),
    CONSTRAINT fk_encounter_diagnosis_encounter
        FOREIGN KEY (encounter_id) REFERENCES clinical_encounter(encounter_id) ON DELETE CASCADE,
    CONSTRAINT fk_encounter_diagnosis_icd10
        FOREIGN KEY (icd10_code) REFERENCES icd10_diagnosis(icd10_code),
    CONSTRAINT chk_encounter_diagnosis_stage
        CHECK (diagnosis_stage IN ('PRELIMINARY', 'FINAL')),
    CONSTRAINT chk_encounter_diagnosis_order
        CHECK (display_order >= 0)
);

-- At most one primary diagnosis per encounter and stage
CREATE UNIQUE INDEX uq_encounter_diagnosis_primary
    ON encounter_diagnosis (encounter_id, diagnosis_stage)
    WHERE is_primary = TRUE;

CREATE INDEX idx_encounter_diagnosis_lookup
    ON encounter_diagnosis (encounter_id, diagnosis_stage, display_order);

-- Backfill existing single primary diagnoses from clinical_encounter
INSERT INTO encounter_diagnosis (encounter_id, diagnosis_stage, icd10_code, is_primary, display_order)
SELECT encounter_id, 'PRELIMINARY', preliminary_icd10_code, TRUE, 0
FROM clinical_encounter
WHERE preliminary_icd10_code IS NOT NULL
ON CONFLICT DO NOTHING;

INSERT INTO encounter_diagnosis (encounter_id, diagnosis_stage, icd10_code, is_primary, display_order)
SELECT encounter_id, 'FINAL', final_icd10_code, TRUE, 0
FROM clinical_encounter
WHERE final_icd10_code IS NOT NULL
ON CONFLICT DO NOTHING;

-- Database-level immutability matching trg_clinical_encounter_locked (Circular 46/2018/TT-BYT)
CREATE OR REPLACE FUNCTION reject_locked_encounter_diagnosis_change() RETURNS trigger AS $$
DECLARE
    v_encounter_id VARCHAR(50);
    v_is_locked    BOOLEAN;
BEGIN
    v_encounter_id := COALESCE(NEW.encounter_id, OLD.encounter_id);
    SELECT is_locked INTO v_is_locked
    FROM clinical_encounter
    WHERE encounter_id = v_encounter_id;

    IF COALESCE(v_is_locked, FALSE) THEN
        RAISE EXCEPTION 'encounter_diagnosis for locked clinical_encounter % cannot be changed', v_encounter_id
            USING ERRCODE = 'integrity_constraint_violation';
    END IF;

    IF TG_OP = 'DELETE' THEN
        RETURN OLD;
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_encounter_diagnosis_locked
    BEFORE INSERT OR UPDATE OR DELETE ON encounter_diagnosis
    FOR EACH ROW EXECUTE FUNCTION reject_locked_encounter_diagnosis_change();
