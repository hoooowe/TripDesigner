package com.tripdesigner.common.mq;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class WorkflowInboxService {

    private final JdbcTemplate jdbcTemplate;

    @Value("${trip.messaging.inbox.max-attempts:3}")
    private int maxAttempts;

    @Value("${trip.messaging.inbox.lease-seconds:120}")
    private int leaseSeconds;

    public enum ClaimOutcome {
        CLAIMED,
        BUSY,
        DUPLICATE
    }

    public record ClaimResult(ClaimOutcome outcome, String claimToken) {
    }

    @Transactional
    public ClaimResult claim(String messageId) {
        Timestamp deadline = nextDeadline();
        String claimToken = UUID.randomUUID().toString();
        int inserted = jdbcTemplate.update("""
                INSERT INTO mq_inbox (message_id, event_type, status, processing_deadline, claim_token)
                VALUES (?, 'AI_WORKFLOW_REQUESTED', 'PROCESSING', ?, ?)
                ON CONFLICT (message_id) DO NOTHING
                """, messageId, deadline, claimToken);
        if (inserted == 1) {
            return new ClaimResult(ClaimOutcome.CLAIMED, claimToken);
        }
        int reclaimed = jdbcTemplate.update("""
                UPDATE mq_inbox
                SET status = 'PROCESSING',
                    attempts = attempts + 1,
                    last_error = NULL,
                    processing_deadline = ?,
                    claim_token = ?,
                    updated_at = CURRENT_TIMESTAMP
                WHERE message_id = ?
                  AND attempts < ?
                  AND (status = 'FAILED'
                       OR (status = 'PROCESSING' AND processing_deadline <= CURRENT_TIMESTAMP))
                """, deadline, claimToken, messageId, maxAttempts);
        if (reclaimed == 1) {
            return new ClaimResult(ClaimOutcome.CLAIMED, claimToken);
        }

        String status = jdbcTemplate.queryForObject(
                "SELECT status FROM mq_inbox WHERE message_id = ?", String.class, messageId);
        return new ClaimResult(
                "PROCESSING".equals(status) ? ClaimOutcome.BUSY : ClaimOutcome.DUPLICATE,
                null);
    }

    @Transactional
    public boolean renew(String messageId, String claimToken) {
        return jdbcTemplate.update("""
                UPDATE mq_inbox
                SET processing_deadline = ?, updated_at = CURRENT_TIMESTAMP
                WHERE message_id = ? AND status = 'PROCESSING' AND claim_token = ?
                """, nextDeadline(), messageId, claimToken) == 1;
    }

    @Transactional
    public boolean complete(String messageId, String claimToken) {
        return jdbcTemplate.update("""
                UPDATE mq_inbox
                SET status = 'COMPLETED',
                    completed_at = CURRENT_TIMESTAMP,
                    processing_deadline = NULL,
                    claim_token = NULL,
                    updated_at = CURRENT_TIMESTAMP
                WHERE message_id = ? AND status = 'PROCESSING' AND claim_token = ?
                """, messageId, claimToken) == 1;
    }

    @Transactional
    public boolean fail(String messageId, String claimToken, String errorMessage) {
        return jdbcTemplate.update("""
                UPDATE mq_inbox
                SET status = 'FAILED',
                    last_error = ?,
                    processing_deadline = NULL,
                    claim_token = NULL,
                    updated_at = CURRENT_TIMESTAMP
                WHERE message_id = ? AND status = 'PROCESSING' AND claim_token = ?
                """, abbreviate(errorMessage), messageId, claimToken) == 1;
    }

    private String abbreviate(String message) {
        if (message == null) {
            return "workflow failed";
        }
        return message.length() <= 1000 ? message : message.substring(0, 1000);
    }

    private Timestamp nextDeadline() {
        return Timestamp.from(Instant.now().plusSeconds(Math.max(30, leaseSeconds)));
    }
}
