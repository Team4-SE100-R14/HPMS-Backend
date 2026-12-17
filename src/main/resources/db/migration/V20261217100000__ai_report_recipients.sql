-- Configured Email and Telegram recipients for UC-REPORT-07 AI Executive Reports.
CREATE TABLE IF NOT EXISTS ai_report_recipient (
    recipient_id VARCHAR(50) PRIMARY KEY,
    channel      VARCHAR(20)  NOT NULL CHECK (channel IN ('EMAIL', 'TELEGRAM')),
    destination  VARCHAR(255) NOT NULL,
    label        VARCHAR(120),
    active       BOOLEAN      NOT NULL DEFAULT TRUE,
    created_by   VARCHAR(50),
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at   TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_ai_report_recipient_channel_dest UNIQUE (channel, destination)
);

CREATE INDEX IF NOT EXISTS idx_ai_report_recipient_active_channel
    ON ai_report_recipient (active, channel);
