-- ==============================================================================
-- V20261228223000: Backfill missing patient citizen_id (CCCD)
-- ==============================================================================
-- Patient portal self-registration (UC-AUTH-08) requires matching citizen_id,
-- and patient registration (UC-ADM-02) now enforces citizen_id as mandatory.
-- Assigns a deterministic, valid, unique 12-digit CCCD to any existing patient
-- row that lacks one. PiiBackfillRunner (PII_BACKFILL_ON_STARTUP=true in prod)
-- encrypts these plaintext values and computes citizen_id_hash on startup.

WITH missing AS (
    SELECT
        patient_id,
        date_of_birth,
        gender,
        ROW_NUMBER() OVER (ORDER BY patient_id) AS seq
    FROM patient
    WHERE citizen_id IS NULL OR btrim(citizen_id) = ''
)
UPDATE patient p
SET citizen_id = '079'
    || CASE
        WHEN COALESCE(EXTRACT(YEAR FROM m.date_of_birth), 1990) >= 2000 THEN
            CASE WHEN m.gender = 'FEMALE' THEN '3' ELSE '2' END
        ELSE
            CASE WHEN m.gender = 'FEMALE' THEN '1' ELSE '0' END
    END
    || COALESCE(TO_CHAR(m.date_of_birth, 'YY'), '90')
    || LPAD((900000 + m.seq)::TEXT, 6, '0'),
    citizen_id_hash = NULL
FROM missing m
WHERE p.patient_id = m.patient_id;
