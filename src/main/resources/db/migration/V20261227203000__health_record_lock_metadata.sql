-- ==============================================================================
-- Migration V20261227203000: Health Record Lock Metadata (SM-04 / D2-04)
-- ==============================================================================

ALTER TABLE health_record
    ADD COLUMN IF NOT EXISTS lock_reason VARCHAR(500),
    ADD COLUMN IF NOT EXISTS locked_at   TIMESTAMP WITH TIME ZONE,
    ADD COLUMN IF NOT EXISTS locked_by   VARCHAR(50);

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'fk_health_record_locked_by'
    ) THEN
        ALTER TABLE health_record
            ADD CONSTRAINT fk_health_record_locked_by
                FOREIGN KEY (locked_by) REFERENCES user_account(user_id) ON DELETE SET NULL;
    END IF;
END $$;
