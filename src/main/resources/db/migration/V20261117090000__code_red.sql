-- ==============================================================================
-- Migration V20261117090000: Code Red
-- ==============================================================================
-- A patient in a life-threatening state is put at the head of the emergency queue before anyone
-- has asked who they are.
--
--   * patient.is_temporary marks a patient created for such a visit: the name, date of birth and
--     phone number are placeholders until the front desk enters the real identity.
--   * clinical_encounter.is_code_red records that the visit entered through Code Red. It stays
--     true after the identity is completed, so the history of the visit is not lost.
-- ==============================================================================

ALTER TABLE patient ADD COLUMN is_temporary BOOLEAN NOT NULL DEFAULT FALSE;

ALTER TABLE clinical_encounter ADD COLUMN is_code_red BOOLEAN NOT NULL DEFAULT FALSE;

-- A Code Red visit is always an emergency.
ALTER TABLE clinical_encounter ADD CONSTRAINT chk_encounter_code_red_emergency
    CHECK (NOT is_code_red OR acuity_category = 'EMERGENCY');

-- Listing the Code Red visits of a department.
CREATE INDEX idx_encounter_code_red ON clinical_encounter(department_code, queue_date) WHERE is_code_red;
