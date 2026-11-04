-- ==============================================================================
-- Migration V20261104090100: Per-Year Identifier Counters (NV-YY-xxxx)
-- ==============================================================================
-- One row per prefix and year, e.g. 'NV-26'. The row is locked (SELECT ... FOR UPDATE) while a code
-- is taken, so concurrent requests receive consecutive, unique numbers.
-- ==============================================================================

CREATE TABLE code_sequence (
    sequence_key VARCHAR(20) PRIMARY KEY,
    last_value   INT         NOT NULL DEFAULT 0,
    CONSTRAINT chk_code_sequence_value CHECK (last_value >= 0)
);
