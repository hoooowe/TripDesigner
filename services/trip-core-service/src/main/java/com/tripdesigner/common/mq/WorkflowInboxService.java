package com.tripdesigner.common.mq;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class WorkflowInboxService {

    private final JdbcTemplate jdbcTemplate;

    @Value("${trip.messaging.inbox.max-attempts:3}")
    private int maxAttempts;

    @Transactional
    public boolean claim(String messageId) {
        int inserted = jdbcTemplate.update("""
                INSERT INTO mq_inbox (message_id, event_type, status)
                VALUES (?, 'AI_WORKFLOW_REQUESTED', 'PROCESSING')
                ON CONFLICT (message_id) DO NOTHING
                """, messageId);
        if (inserted == 1) {
            return true;
        }
        return jdbcTemplate.update("""
                UPDATE mq_inbox
                SET status = 'PROCESSING',
                    attempts = attempts + 1,
                    last_error = NULL,
                    updated_at = CURRENT_TIMESTAMP
                WHERE message_id = ?
                  AND status = 'FAILED'
                  AND attempts < ?
                """, messageId, maxAttempts) == 1;
    }

    @Transactional
    public void complete(String messageId) {
        jdbcTemplate.update("""
                UPDATE mq_inbox
                SET status = 'COMPLETED',
                    completed_at = CURRENT_TIMESTAMP,
                    updated_at = CURRENT_TIMESTAMP
                WHERE message_id = ?
                """, messageId);
    }

    @Transactional
    public void fail(String messageId, String errorMessage) {
        jdbcTemplate.update("""
                UPDATE mq_inbox
                SET status = 'FAILED',
                    last_error = ?,
                    updated_at = CURRENT_TIMESTAMP
                WHERE message_id = ?
                """, abbreviate(errorMessage), messageId);
    }

    private String abbreviate(String message) {
        if (message == null) {
            return "workflow failed";
        }
        return message.length() <= 1000 ? message : message.substring(0, 1000);
    }
}
