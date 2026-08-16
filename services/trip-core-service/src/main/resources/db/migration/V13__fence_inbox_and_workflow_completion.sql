ALTER TABLE mq_inbox
    ADD COLUMN IF NOT EXISTS claim_token VARCHAR(64);

CREATE TABLE IF NOT EXISTS workflow_completions (
    session_id      BIGINT PRIMARY KEY REFERENCES workflow_sessions(id) ON DELETE CASCADE,
    completed_at    TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
