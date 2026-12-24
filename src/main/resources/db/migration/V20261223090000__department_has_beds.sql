-- ==============================================================================
-- Migration V20261223090000: Configurable Bed Support per Department (has_beds)
-- ==============================================================================
-- Allows administrators to configure which departments can own hospital beds
-- independently of a hardcoded 5-department list or fixed department_type.
-- ==============================================================================

ALTER TABLE department
    ADD COLUMN has_beds BOOLEAN NOT NULL DEFAULT FALSE;

-- Backfill existing inpatient departments and any department that already owns beds
UPDATE department
SET has_beds = TRUE
WHERE department_type = 'INPATIENT'
   OR department_code IN (SELECT DISTINCT department_code FROM bed);
