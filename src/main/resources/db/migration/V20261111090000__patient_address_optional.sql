-- ==============================================================================
-- Migration V20261111090000: Patient Address Becomes Optional
-- ==============================================================================
-- UC-ADM-02 (patient registration at the front desk) has no address field, so a
-- patient can exist without one.
-- ==============================================================================

ALTER TABLE patient ALTER COLUMN address DROP NOT NULL;
