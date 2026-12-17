-- ==============================================================================
-- Migration V20261213090000: Workstation lock state on the session row
-- ==============================================================================
--   The lock and the count of wrong unlock passwords live in the database, so a
--   locked workstation stays locked when Redis, which only caches the state, is down.
-- ==============================================================================

ALTER TABLE session
    ADD COLUMN workstation_locked_at  TIMESTAMP WITH TIME ZONE,
    ADD COLUMN unlock_failed_attempts INT NOT NULL DEFAULT 0;

ALTER TABLE session ADD CONSTRAINT chk_session_unlock_failed_attempts
    CHECK (unlock_failed_attempts >= 0);
