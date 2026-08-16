CREATE TABLE IF NOT EXISTS ai_tool_executions (
    id              BIGSERIAL PRIMARY KEY,
    execution_key   VARCHAR(64) NOT NULL UNIQUE,
    session_id      BIGINT NOT NULL REFERENCES workflow_sessions(id) ON DELETE CASCADE,
    agent_name      VARCHAR(64) NOT NULL,
    tool_name       VARCHAR(100) NOT NULL,
    status          VARCHAR(20) NOT NULL,
    result          TEXT,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_ai_tool_execution_status CHECK (status IN ('PROCESSING', 'COMPLETED'))
);

CREATE INDEX IF NOT EXISTS idx_ai_tool_executions_session
    ON ai_tool_executions(session_id, agent_name, created_at);
