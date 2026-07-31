CREATE INDEX idx_workflow_sessions_user_active_created
    ON workflow_sessions (user_id, created_at DESC)
    WHERE status IN ('PENDING', 'RUNNING');
