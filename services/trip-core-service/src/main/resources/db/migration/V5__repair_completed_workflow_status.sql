WITH completed_workflows AS (
    SELECT
        session_id,
        MAX(completed_at) AS last_completed_at
    FROM workflow_steps
    WHERE status = 'COMPLETED'
      AND agent_name IN (
          'planner',
          'transport',
          'dining',
          'sightseeing',
          'accommodation',
          'budget',
          'weather',
          'activity',
          'reflection'
      )
    GROUP BY session_id
    HAVING COUNT(DISTINCT agent_name) = 9
)
UPDATE workflow_sessions AS session
SET status = 'COMPLETED',
    error_message = NULL,
    completed_at = COALESCE(session.completed_at, completed.last_completed_at, now()),
    updated_at = now()
FROM completed_workflows AS completed
WHERE session.id = completed.session_id
  AND session.status IN ('PENDING', 'RUNNING')
  AND NOT EXISTS (
      SELECT 1
      FROM workflow_steps AS active_step
      WHERE active_step.session_id = session.id
        AND active_step.status IN ('PENDING', 'RUNNING')
  );
