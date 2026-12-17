-- ==============================================================================
-- Migration V20261213100000: Optimistic lock version of the session row
-- ==============================================================================
--   Every write of a session checks and raises the version, so a request that read
--   the row before another one changed it is refused instead of overwriting it.
-- ==============================================================================

ALTER TABLE session ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
