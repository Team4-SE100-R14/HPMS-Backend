-- ==============================================================================
-- Migration V20261227213000: Blood Type (ABO) & Rh Factor on Health Record (D2-03)
-- ==============================================================================

ALTER TABLE health_record
    ADD COLUMN IF NOT EXISTS blood_type VARCHAR(5),
    ADD COLUMN IF NOT EXISTS rh_factor  VARCHAR(5);

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'chk_health_record_blood_type'
    ) THEN
        ALTER TABLE health_record
            ADD CONSTRAINT chk_health_record_blood_type
                CHECK (blood_type IS NULL OR blood_type IN ('A', 'B', 'AB', 'O'));
    END IF;
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'chk_health_record_rh_factor'
    ) THEN
        ALTER TABLE health_record
            ADD CONSTRAINT chk_health_record_rh_factor
                CHECK (rh_factor IS NULL OR rh_factor IN ('Rh+', 'Rh-'));
    END IF;
END $$;
