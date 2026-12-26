-- ==============================================================================
-- Migration V20261227090000: Add Avatar Columns to user_account for All Roles
-- ==============================================================================

ALTER TABLE user_account
    ADD COLUMN IF NOT EXISTS avatar_key VARCHAR(300),
    ADD COLUMN IF NOT EXISTS avatar_content_type VARCHAR(50);
