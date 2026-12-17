-- ==============================================================================
-- Migration V20261216090000: Medical history linked to ICD-10, and who recorded health record entries
-- ==============================================================================
--   * medical_history.icd10_code ties a condition to the standard catalog, whose is_chronic_disease flag
--     tells which conditions are chronic. It stays empty for a condition that has no catalog code.
--   * Both tables keep the doctor who recorded the entry and the visit it was recorded in. Rows written
--     before this migration have neither.
--   * The date checks compare with the hospital's calendar day: CURRENT_DATE follows the time zone of the
--     session, so a UTC session refused "today" during the first seven hours of the day in Viet Nam.
-- ==============================================================================

ALTER TABLE medical_history
    ADD COLUMN icd10_code           VARCHAR(20),
    ADD COLUMN recorded_by_staff_id VARCHAR(50),
    ADD COLUMN encounter_id         VARCHAR(50),
    ADD CONSTRAINT fk_medical_history_icd10
        FOREIGN KEY (icd10_code) REFERENCES icd10_diagnosis(icd10_code) ON DELETE RESTRICT,
    ADD CONSTRAINT fk_medical_history_recorder
        FOREIGN KEY (recorded_by_staff_id) REFERENCES medical_staff(staff_id) ON DELETE RESTRICT,
    ADD CONSTRAINT fk_medical_history_encounter
        FOREIGN KEY (encounter_id) REFERENCES clinical_encounter(encounter_id) ON DELETE RESTRICT;

ALTER TABLE drug_allergy_history
    ADD COLUMN recorded_by_staff_id VARCHAR(50),
    ADD COLUMN encounter_id         VARCHAR(50),
    ADD CONSTRAINT fk_drug_allergy_recorder
        FOREIGN KEY (recorded_by_staff_id) REFERENCES medical_staff(staff_id) ON DELETE RESTRICT,
    ADD CONSTRAINT fk_drug_allergy_encounter
        FOREIGN KEY (encounter_id) REFERENCES clinical_encounter(encounter_id) ON DELETE RESTRICT;

-- A coded disease is ongoing at most once in a health record.
CREATE UNIQUE INDEX uq_medical_history_ongoing_icd10
    ON medical_history (record_id, icd10_code)
    WHERE status = 'ONGOING' AND icd10_code IS NOT NULL;

ALTER TABLE medical_history DROP CONSTRAINT chk_medical_history_date;
ALTER TABLE medical_history ADD CONSTRAINT chk_medical_history_date
    CHECK (diagnosis_date <= (CURRENT_TIMESTAMP AT TIME ZONE 'Asia/Ho_Chi_Minh')::date);

ALTER TABLE drug_allergy_history DROP CONSTRAINT chk_drug_allergy_date;
ALTER TABLE drug_allergy_history ADD CONSTRAINT chk_drug_allergy_date
    CHECK (recorded_date <= (CURRENT_TIMESTAMP AT TIME ZONE 'Asia/Ho_Chi_Minh')::date);
