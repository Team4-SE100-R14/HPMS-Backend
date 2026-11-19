-- ==============================================================================
-- Migration V20261117100000: Index of the waiting queue
-- ==============================================================================
-- clinical_encounter is written on every reception, so an index is kept only where a query
-- needs it, and is shaped like that query.
--
-- The queue is read as "waiting visits of one department, in calling order": priority first
-- (an emergency is called before any other visit), then the reception day, then the order of
-- arrival. idx_encounter_queue is replaced, not added to, by an index that holds only waiting
-- rows in exactly that order, so reading a queue needs no sort and a visit that is no longer
-- waiting costs nothing to keep in it.
-- ==============================================================================

DROP INDEX idx_encounter_queue;

CREATE INDEX idx_encounter_queue
    ON clinical_encounter(department_code, priority_level, queue_date, queue_number)
    WHERE status = 'WAITING';
