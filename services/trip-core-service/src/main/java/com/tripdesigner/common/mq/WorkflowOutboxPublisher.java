package com.tripdesigner.common.mq;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;

@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "trip.messaging.outbox", name = "enabled",
        havingValue = "true", matchIfMissing = true)
public class WorkflowOutboxPublisher {

    private final com.fasterxml.jackson.databind.ObjectMapper objectMapper;
    private final WorkflowMessageProducer messageProducer;
    private final WorkflowOutboxClaimService claimService;

    @Value("${trip.messaging.outbox.batch-size:20}")
    private int batchSize;

    @Value("${trip.messaging.outbox.max-attempts:8}")
    private int maxAttempts;

    @Value("${trip.messaging.outbox.claim-timeout-seconds:300}")
    private int claimTimeoutSeconds;

    /**
     * 行锁 + SKIP LOCKED 支持多实例并行发布。Rabbit Confirm 成功后才标记 PUBLISHED。
     * Broker 确认成功但数据库提交前崩溃会产生重复消息，由 Consumer Inbox 去重。
    */
    @Scheduled(fixedDelayString = "${trip.messaging.outbox.poll-interval-ms:1000}")
    public void publishPending() {
        for (WorkflowOutboxEvent event : claimService.claimBatch(batchSize, claimTimeoutSeconds)) {
            try {
                WorkflowTaskMessage task = objectMapper.readValue(
                        event.payload(), WorkflowTaskMessage.class);
                messageProducer.sendWorkflowTaskReliably(task);
                if (!claimService.markPublished(event)) {
                    log.warn("workflow outbox publish confirm ignored after claim expired: eventId={}",
                            event.eventId());
                }
            } catch (Exception e) {
                int attempts = event.attempts() + 1;
                String status = attempts >= maxAttempts ? "DEAD" : "FAILED";
                long delaySeconds = Math.min(300, 1L << Math.min(attempts, 8));
                claimService.markFailed(event, attempts, status,
                        Instant.now().plusSeconds(delaySeconds), abbreviate(e.getMessage()));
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
}
