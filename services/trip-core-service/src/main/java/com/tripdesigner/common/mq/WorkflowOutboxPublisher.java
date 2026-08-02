package com.tripdesigner.common.mq;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;

@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "trip.messaging.outbox", name = "enabled",
        havingValue = "true", matchIfMissing = true)
public class WorkflowOutboxPublisher {

    private final JdbcTemplate jdbcTemplate;
    private final com.fasterxml.jackson.databind.ObjectMapper objectMapper;
    private final WorkflowMessageProducer messageProducer;

    @Value("${trip.messaging.outbox.batch-size:20}")
    private int batchSize;

    @Value("${trip.messaging.outbox.max-attempts:8}")
    private int maxAttempts;

    /**
     * 行锁 + SKIP LOCKED 支持多实例并行发布。Rabbit Confirm 成功后才标记 PUBLISHED。
     * Broker 确认成功但数据库提交前崩溃会产生重复消息，由 Consumer Inbox 去重。
     */
    @Scheduled(fixedDelayString = "${trip.messaging.outbox.poll-interval-ms:1000}")
    @Transactional
    public void publishPending() {
        List<OutboxEvent> events = jdbcTemplate.query("""
                        SELECT event_id, payload, attempts
                        FROM mq_outbox
                        WHERE status IN ('PENDING', 'FAILED')
                          AND next_attempt_at <= CURRENT_TIMESTAMP
                        ORDER BY created_at
                        LIMIT ?
                        FOR UPDATE SKIP LOCKED
                        """,
                (rs, rowNum) -> new OutboxEvent(
                        rs.getString("event_id"),
                        rs.getString("payload"),
                        rs.getInt("attempts")),
                batchSize);

        for (OutboxEvent event : events) {
            jdbcTemplate.update("""
                    UPDATE mq_outbox
                    SET status = 'SENDING', claimed_at = CURRENT_TIMESTAMP
                    WHERE event_id = ?
                    """, event.eventId());
            try {
                WorkflowTaskMessage task = objectMapper.readValue(
                        event.payload(), WorkflowTaskMessage.class);
                messageProducer.sendWorkflowTaskReliably(task);
                jdbcTemplate.update("""
                        UPDATE mq_outbox
                        SET status = 'PUBLISHED',
                            published_at = CURRENT_TIMESTAMP,
                            last_error = NULL
                        WHERE event_id = ?
                        """, event.eventId());
            } catch (Exception e) {
                int attempts = event.attempts() + 1;
                String status = attempts >= maxAttempts ? "DEAD" : "FAILED";
                long delaySeconds = Math.min(300, 1L << Math.min(attempts, 8));
                jdbcTemplate.update("""
                                UPDATE mq_outbox
                                SET status = ?,
                                    attempts = ?,
                                    next_attempt_at = ?,
                                    last_error = ?
                                WHERE event_id = ?
                                """,
                        status,
                        attempts,
                        Timestamp.from(Instant.now().plusSeconds(delaySeconds)),
                        abbreviate(e.getMessage()),
                        event.eventId());
                log.warn("workflow outbox publish failed: eventId={}, attempts={}, status={}",
                        event.eventId(), attempts, status, e);
            }
        }
    }

    private String abbreviate(String message) {
        if (message == null) {
            return "unknown publish failure";
        }
        return message.length() <= 1000 ? message : message.substring(0, 1000);
    }

    private record OutboxEvent(String eventId, String payload, int attempts) {
    }
}
