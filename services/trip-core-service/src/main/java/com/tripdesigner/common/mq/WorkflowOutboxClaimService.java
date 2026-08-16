package com.tripdesigner.common.mq;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Keeps database locks and transactions away from RabbitMQ network I/O. */
@Service
@RequiredArgsConstructor
public class WorkflowOutboxClaimService {

    private final JdbcTemplate jdbcTemplate;

    @Transactional
    public List<WorkflowOutboxEvent> claimBatch(int requestedBatchSize, int claimTimeoutSeconds) {
        int batchSize = Math.max(1, Math.min(requestedBatchSize, 200));
        Timestamp staleBefore = Timestamp.from(Instant.now().minusSeconds(Math.max(30, claimTimeoutSeconds)));
        List<WorkflowOutboxEvent> selected = jdbcTemplate.query("""
                        SELECT event_id, payload, attempts
                        FROM mq_outbox
                        WHERE (status IN ('PENDING', 'FAILED') AND next_attempt_at <= CURRENT_TIMESTAMP)
                           OR (status = 'SENDING' AND claimed_at <= ?)
                        ORDER BY created_at
                        LIMIT ?
                        FOR UPDATE SKIP LOCKED
                        """,
                (rs, rowNum) -> new WorkflowOutboxEvent(
                        rs.getString("event_id"), rs.getString("payload"), rs.getInt("attempts"), null),
                staleBefore, batchSize);

        List<WorkflowOutboxEvent> claimed = new ArrayList<>(selected.size());
        for (WorkflowOutboxEvent event : selected) {
            String claimToken = UUID.randomUUID().toString();
            jdbcTemplate.update("""
                    UPDATE mq_outbox
                    SET status = 'SENDING', claimed_at = CURRENT_TIMESTAMP, claim_token = ?
                    WHERE event_id = ?
                    """, claimToken, event.eventId());
            claimed.add(new WorkflowOutboxEvent(
                    event.eventId(), event.payload(), event.attempts(), claimToken));
        }
        return claimed;
    }

    @Transactional
    public boolean markPublished(WorkflowOutboxEvent event) {
        return jdbcTemplate.update("""
                UPDATE mq_outbox
                SET status = 'PUBLISHED', published_at = CURRENT_TIMESTAMP,
                    last_error = NULL, claim_token = NULL
                WHERE event_id = ? AND status = 'SENDING' AND claim_token = ?
                """, event.eventId(), event.claimToken()) == 1;
    }

    @Transactional
    public boolean markFailed(WorkflowOutboxEvent event, int attempts, String status,
                              Instant nextAttemptAt, String lastError) {
        return jdbcTemplate.update("""
                UPDATE mq_outbox
                SET status = ?, attempts = ?, next_attempt_at = ?, last_error = ?, claim_token = NULL
                WHERE event_id = ? AND status = 'SENDING' AND claim_token = ?
                """, status, attempts, Timestamp.from(nextAttemptAt), lastError,
                event.eventId(), event.claimToken()) == 1;
    }
}
