-- ==============================================================================
-- Migration V20261226110000: Add Patient Avatar Object Key Columns (Ticket 12)
-- ==============================================================================

ALTER TABLE patient
    ADD COLUMN IF NOT EXISTS avatar_key VARCHAR(300),
    ADD COLUMN IF NOT EXISTS avatar_content_type VARCHAR(50);
