-- ==============================================================================
-- Migration V20261202090000: Safe retries of the requests that create a prescription
-- ==============================================================================
--   The first save of a draft and the creation of a replacement may carry the client's Idempotency-Key. The key and
--   a fingerprint of the request are kept on the prescription that request created, so that the same request sent
--   again (a double click, a retry after a lost response) is answered with that prescription instead of a refusal or
--   a second one. The same key with a different request is refused.
-- ==============================================================================

ALTER TABLE prescription
    ADD COLUMN idempotency_key     VARCHAR(64),
    ADD COLUMN request_fingerprint VARCHAR(64);

-- One prescription per key on an encounter; rows created without a key are left out of the index.
CREATE UNIQUE INDEX uq_prescription_idempotency
    ON prescription (encounter_id, idempotency_key)
    WHERE idempotency_key IS NOT NULL;
