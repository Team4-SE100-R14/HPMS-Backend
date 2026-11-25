-- ==============================================================================
-- Migration V20261122090000: Reception Queue (UC-ADM-03)
-- ==============================================================================
-- A receptionist registers a visit and the patient joins the queue of one department:
-- EMERGENCY goes to the emergency department (priority 1), everything else to the outpatient
-- department (priority 2). The queue is the set of WAITING rows of clinical_encounter, so it
-- survives a restart of the application; queue_number gives the order inside a department
-- for one day.
--
--   * doctor_id is optional: nobody has examined the patient yet, the doctor is set when the
--     patient is called into the examination.
--   * department_code is the queue the visit belongs to; queue_date is the hospital's calendar
--     day, so numbering starts again from 1 every day.
--   * queue_counter hands out queue_number: one row per department and day, bumped by a single
--     atomic statement so two receptionists never receive the same number.
--   * A patient has at most one open visit (WAITING, IN_PROGRESS or AWAITING_LAB).
-- ==============================================================================

ALTER TABLE clinical_encounter ALTER COLUMN doctor_id DROP NOT NULL;

ALTER TABLE clinical_encounter ADD COLUMN department_code VARCHAR(50);
ALTER TABLE clinical_encounter ADD COLUMN queue_date DATE;

ALTER TABLE clinical_encounter ADD CONSTRAINT fk_encounter_department
    FOREIGN KEY (department_code) REFERENCES department(department_code) ON DELETE RESTRICT;

-- Intake is binary: priority 1 for EMERGENCY, 2 for NON_EMERGENCY, and a visit that has a
-- classification always names its department.
ALTER TABLE clinical_encounter DROP CONSTRAINT chk_encounter_priority;
ALTER TABLE clinical_encounter ADD CONSTRAINT chk_encounter_priority
    CHECK (priority_level IS NULL OR priority_level IN (1, 2));
ALTER TABLE clinical_encounter ADD CONSTRAINT chk_encounter_triage CHECK (
    acuity_category IS NULL
    OR (department_code IS NOT NULL
        AND ((acuity_category = 'EMERGENCY' AND priority_level = 1)
          OR (acuity_category = 'NON_EMERGENCY' AND priority_level = 2))));

CREATE TABLE queue_counter (
    department_code VARCHAR(50) NOT NULL,
    queue_date      DATE        NOT NULL,
    last_number     INT         NOT NULL,
    PRIMARY KEY (department_code, queue_date),
    CONSTRAINT fk_queue_counter_department FOREIGN KEY (department_code)
        REFERENCES department(department_code) ON DELETE RESTRICT
);

-- One open visit per patient. The database decides when two receptionists race.
CREATE UNIQUE INDEX uq_encounter_one_open_per_patient ON clinical_encounter(patient_id)
    WHERE status IN ('WAITING', 'IN_PROGRESS', 'AWAITING_LAB');

-- Safety net behind queue_counter: a number is used once per department and day.
CREATE UNIQUE INDEX uq_encounter_queue_number ON clinical_encounter(department_code, queue_date, queue_number)
    WHERE queue_number IS NOT NULL;

-- Reading a queue: one department, one day, waiting visits in calling order.
CREATE INDEX idx_encounter_queue ON clinical_encounter(department_code, queue_date, status, priority_level, queue_number);
