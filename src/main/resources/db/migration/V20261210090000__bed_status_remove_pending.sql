-- ==============================================================================
-- Migration V20261210090000: Simplify bed_status to AVAILABLE, OCCUPIED, MAINTENANCE
-- ==============================================================================
--   PENDING_DISINFECTION was merged into MAINTENANCE; normalize any existing rows
--   and tighten chk_bed_status to match the three-state bed lifecycle.
-- ==============================================================================

UPDATE bed SET bed_status = 'MAINTENANCE' WHERE bed_status = 'PENDING_DISINFECTION';

ALTER TABLE bed DROP CONSTRAINT chk_bed_status;
ALTER TABLE bed ADD CONSTRAINT chk_bed_status
    CHECK (bed_status IN ('AVAILABLE', 'OCCUPIED', 'MAINTENANCE'));
