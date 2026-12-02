-- ==============================================================================
-- Migration V20261125090000: When the examination of a visit started
-- ==============================================================================
-- A visit is received (exam_date_time), waits in a queue, and is then called in by a doctor.
-- started_at is the moment the doctor called the patient in: it is empty while the visit waits.
-- Visits that were already past waiting when this was added have no start time.
--
-- A doctor examines one patient at a time. The call locks the doctor's own row and looks for a
-- visit of that doctor in progress, so the rule holds without a unique index (a unique index
-- would also refuse the many visits other tests and tools write for one doctor). This index
-- makes that look-up read only the visits in progress.
-- ==============================================================================

ALTER TABLE clinical_encounter ADD COLUMN started_at TIMESTAMP WITH TIME ZONE;

CREATE INDEX idx_encounter_doctor_in_progress ON clinical_encounter(doctor_id) WHERE status = 'IN_PROGRESS';
