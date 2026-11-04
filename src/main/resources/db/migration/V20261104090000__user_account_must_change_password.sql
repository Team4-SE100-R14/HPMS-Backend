-- ==============================================================================
-- Migration V20261104090000: Forced Password Change Flag
-- ==============================================================================
-- Set when an administrator creates an account or resets a password: the temporary password is
-- known to the administrator, so the user must replace it before anything else is allowed.
-- Existing accounts (seed data) are not affected.
-- ==============================================================================

ALTER TABLE user_account ADD COLUMN must_change_password BOOLEAN NOT NULL DEFAULT FALSE;
