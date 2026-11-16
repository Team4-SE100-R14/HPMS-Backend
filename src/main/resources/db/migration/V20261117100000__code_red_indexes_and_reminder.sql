-- ==============================================================================
-- Migration V20261117100000: Code Red indexes and the identity reminder
-- ==============================================================================
-- clinical_encounter is written on every reception, so an index is kept only where a query
-- needs it, and is shaped like that query.
--
--   * identity_reminded_at: when the front desk was reminded that the identity of a Code Red
--     patient is about to be due. One reminder per visit, so it is set by the statement that
--     picks the visit and a visit is never picked twice, even by two application nodes.
--   * idx_encounter_code_red follows the list of Code Red visits still without an identity
--     (oldest first) and the reminder, and holds Code Red rows only, so other visits cost
--     nothing to write.
--   * idx_encounter_queue is replaced, not added to: the queue is read as "waiting visits of
--     a department, Code Red first, then by priority and arrival", and the new index holds
--     only waiting rows in exactly that order.
-- patient.is_temporary gets no index: queries reach the patient through the visit, and the
-- search filter "is_temporary = false" matches nearly every row.
-- ==============================================================================

ALTER TABLE clinical_encounter ADD COLUMN identity_reminded_at TIMESTAMP WITH TIME ZONE;

DROP INDEX idx_encounter_code_red;
CREATE INDEX idx_encounter_code_red ON clinical_encounter(created_at, encounter_id) WHERE is_code_red;

DROP INDEX idx_encounter_queue;
CREATE INDEX idx_encounter_queue
    ON clinical_encounter(department_code, is_code_red DESC, priority_level, queue_date, queue_number)
    WHERE status = 'WAITING';
