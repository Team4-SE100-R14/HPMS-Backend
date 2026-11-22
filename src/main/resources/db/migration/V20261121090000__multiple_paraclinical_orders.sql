-- ==============================================================================
-- Migration V20261121090000: several paraclinical orders per encounter, one at a time
-- ==============================================================================
-- Diagram 3 of "HPMS-7. State Machine Diagram" lets an encounter go DangKham -> ChoKetQuaCLS -> DangKham several
-- times "if more tests come up", so an encounter may have more than one paraclinical order, one after the other.
--
--   * UNIQUE(encounter_id) goes: it allowed a single order per encounter.
--   * acknowledged_at / acknowledged_by record the doctor reading the results of a completed order. The diagram brings
--     the encounter back to DangKham only when the results are in "and the doctor reads them", so an order stays open
--     until then.
--   * At most ONE order per encounter may be open (not acknowledged yet). This partial unique index is what keeps the
--     orders strictly sequential, however the application is called.
--   * Only a completed order can be acknowledged.
--   * idempotency_key is the key the client sent with the request that created the order; the same key on the same
--     encounter never creates a second order (the encounter alone can no longer identify a retry).

ALTER TABLE paraclinical_order DROP CONSTRAINT paraclinical_order_encounter_id_key;

ALTER TABLE paraclinical_order ADD COLUMN acknowledged_at  TIMESTAMP WITH TIME ZONE;
ALTER TABLE paraclinical_order ADD COLUMN acknowledged_by  VARCHAR(50);
ALTER TABLE paraclinical_order ADD COLUMN idempotency_key  VARCHAR(64);

ALTER TABLE paraclinical_order
    ADD CONSTRAINT fk_paraclinical_order_acknowledged_by
    FOREIGN KEY (acknowledged_by) REFERENCES medical_staff(staff_id) ON DELETE SET NULL;

-- Orders that were finished before this migration, on an encounter that is no longer waiting for results, were read
-- already: close them, so that they do not count as the open order of their encounter.
UPDATE paraclinical_order o
   SET acknowledged_at = o.updated_at
 WHERE o.overall_status = 'COMPLETED'
   AND EXISTS (SELECT 1 FROM clinical_encounter e
                WHERE e.encounter_id = o.encounter_id AND e.status <> 'AWAITING_LAB');

ALTER TABLE paraclinical_order
    ADD CONSTRAINT chk_paraclinical_order_acknowledged
    CHECK (acknowledged_at IS NULL OR overall_status = 'COMPLETED');

CREATE UNIQUE INDEX uq_paraclinical_order_open
    ON paraclinical_order(encounter_id) WHERE acknowledged_at IS NULL;

CREATE UNIQUE INDEX uq_paraclinical_order_idempotency
    ON paraclinical_order(encounter_id, idempotency_key) WHERE idempotency_key IS NOT NULL;
