-- ==============================================================================
-- Migration V20261103140000: Refresh Token Family for Rotation & Reuse Detection
-- ==============================================================================
-- Each login starts a new token family. A refresh inserts a new session row in
-- the same family and stamps rotated_at on the row it replaces. Presenting a row
-- that is already rotated means the token was reused, so the whole family is revoked.
-- family_id stays nullable so rows written before the login flow populates it remain
-- valid; readers treat NULL as "the session id is the family".
-- ==============================================================================

ALTER TABLE session ADD COLUMN family_id  VARCHAR(50);
ALTER TABLE session ADD COLUMN rotated_at TIMESTAMP WITH TIME ZONE;

UPDATE session SET family_id = id WHERE family_id IS NULL;

CREATE INDEX idx_session_family_id ON session(family_id);
CREATE INDEX idx_session_refresh_token ON session(refresh_token);
