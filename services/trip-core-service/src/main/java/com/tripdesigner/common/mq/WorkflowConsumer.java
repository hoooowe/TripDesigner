package com.tripdesigner.common.mq;

import com.tripdesigner.ai.trip.agent.WorkflowEngine;
import com.tripdesigner.ai.trip.workflow.WorkflowStatus;
import com.tripdesigner.common.security.UserContext;
import com.tripdesigner.common.security.UserContextHolder;
import com.tripdesigner.common.observability.BusinessMetrics;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.ImmediateRequeueAmqpException;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import jakarta.annotation.PreDestroy;
import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * 工作流任务消费者（Worker）。
 *
 * 从 workflow.queue 消费任务，调用 WorkflowEngine 执行 LLM 推理。
 * 完成后发送结果通知到 workflow.result.exchange，由 WebSocket 端点推送给前端。
 *
 * 失败处理策略：
 * - LLM 调用失败由 Agent 内部重试（默认 3 次，线性退避）
 * - 工作流异常已由 executeCore 捕获并标记 session 为 FAILED
 * - MQ 层面不重新入队，避免重复 LLM 调用浪费成本
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WorkflowConsumer {

    private final WorkflowEngine workflowEngine;
    private final WorkflowMessageProducer messageProducer;
    private final WorkflowInboxService inboxService;
    private final BusinessMetrics businessMetrics;

    @Value("${trip.messaging.inbox.heartbeat-seconds:30}")
    private int heartbeatSeconds;

    @Value("${trip.messaging.inbox.lease-seconds:120}")
    private int leaseSeconds;

    private final ScheduledExecutorService heartbeatExecutor =
            Executors.newSingleThreadScheduledExecutor(r -> {
                Thread thread = new Thread(r, "workflow-inbox-heartbeat");
                thread.setDaemon(true);
                return thread;
            });

    @RabbitListener(queues = RabbitMQConfig.WORKFLOW_QUEUE, concurrency = "1-4")
    public void handleWorkflowTask(WorkflowTaskMessage task) {
        String messageId = task.getMessageId() != null
                ? task.getMessageId()
                : "legacy-workflow-" + task.getSessionId();
        WorkflowInboxService.ClaimResult claim = inboxService.claim(messageId);
        if (claim.outcome() == WorkflowInboxService.ClaimOutcome.BUSY) {
            try {
                messageProducer.sendWorkflowRetryReliably(task);
                log.info("[MQ Consumer] Workflow still leased; deferred duplicate: messageId={}", messageId);
                return;
            } catch (Exception e) {
                throw new ImmediateRequeueAmqpException("failed to defer busy workflow " + messageId, e);
            }
        }
        if (claim.outcome() == WorkflowInboxService.ClaimOutcome.DUPLICATE) {
            businessMetrics.incrementWorkflowDuplicate();
            log.info("[MQ Consumer] Duplicate workflow task ignored: messageId={}, sessionId={}",
                    messageId, task.getSessionId());
            return;
        }

        long startTime = System.currentTimeMillis();
        String claimToken = claim.claimToken();
        ScheduledFuture<?> heartbeat = startHeartbeat(messageId, claimToken);
        businessMetrics.recordWorkflowQueueWait(startTime - task.getCreatedAtEpochMillis());
        log.info("[MQ Consumer] Received workflow task: messageId={}, sessionId={}, user={}, queueWaitMs={}",
                messageId, task.getSessionId(), task.getUserId(),
                startTime - task.getCreatedAtEpochMillis());

        try {
            UserContextHolder.set(new UserContext(task.getUserId(), task.getUserEmail()));
            WorkflowEngine.WorkflowResult result = workflowEngine.executeWithExistingSession(
                    task.getUserId(),
                    task.getUserEmail(),
                    task.getConversationId(),
                    task.getSessionId(),
                    task.getUserRequest());

            Long tripId = result.getTrip() != null ? result.getTrip().getId() : null;
            if (inboxService.complete(messageId, claimToken)) {
                safeSendResult(task, WorkflowStatus.COMPLETED.name(), null, tripId);
            } else {
                log.warn("[MQ Consumer] Completion ignored after inbox lease loss: messageId={}", messageId);
            }
            businessMetrics.recordWorkflowExecution(
                    Duration.ofMillis(System.currentTimeMillis() - startTime), "completed");
            log.info("[MQ Consumer] Workflow completed: sessionId={}, durationMs={}",
                    task.getSessionId(), System.currentTimeMillis() - startTime);
        } catch (Exception e) {
            log.error("[MQ Consumer] Workflow failed: sessionId={}, durationMs={}",
                    task.getSessionId(), System.currentTimeMillis() - startTime, e);
            if (workflowEngine.isCancelled(task.getSessionId())) {
                if (inboxService.complete(messageId, claimToken)) {
                    safeSendResult(task, WorkflowStatus.CANCELLED.name(), null, null);
                }
                businessMetrics.recordWorkflowExecution(
                        Duration.ofMillis(System.currentTimeMillis() - startTime), "cancelled");
                log.info("[MQ Consumer] Cancelled workflow acknowledged: sessionId={}", task.getSessionId());
                return;
            }
            boolean failureRecorded = inboxService.fail(messageId, claimToken, e.getMessage());
            if (!failureRecorded) {
                log.warn("[MQ Consumer] Failure ignored after inbox lease loss: messageId={}", messageId);
            }
            businessMetrics.recordWorkflowExecution(
                    Duration.ofMillis(System.currentTimeMillis() - startTime), "failed");
            if (failureRecorded) {
                safeSendResult(task, WorkflowStatus.FAILED.name(), e.getMessage(), null);
            }
            // 明确拒绝且不重入主队列，由 DLX 转入 workflow.dlq 等待人工重放。
            throw new AmqpRejectAndDontRequeueException(
                    "workflow execution failed: " + messageId, e);
        } finally {
            heartbeat.cancel(false);
            UserContextHolder.clear();
        }
    }

    private ScheduledFuture<?> startHeartbeat(String messageId, String claimToken) {
        // 即使配置错误，也保证心跳频率不会慢于租约的约三分之一。
        int interval = Math.max(5,
                Math.min(heartbeatSeconds, Math.max(5, Math.max(30, leaseSeconds) / 3)));
        return heartbeatExecutor.scheduleAtFixedRate(() -> {
            try {
                if (!inboxService.renew(messageId, claimToken)) {
                    log.warn("[MQ Consumer] Inbox lease heartbeat lost: messageId={}", messageId);
                }
            } catch (Exception e) {
                log.warn("[MQ Consumer] Inbox lease heartbeat failed: messageId={}", messageId, e);
            }
        }, interval, interval, TimeUnit.SECONDS);
    }

    @PreDestroy
    void shutdownHeartbeatExecutor() {
        heartbeatExecutor.shutdownNow();
    }

    private void safeSendResult(
            WorkflowTaskMessage task, String status, String errorMessage, Long tripId) {
        WorkflowResultMessage result = WorkflowResultMessage.builder()
                .sessionId(task.getSessionId())
                .conversationId(task.getConversationId())
                .userId(task.getUserId())
                .status(status)
                .errorMessage(errorMessage)
                .tripId(tripId)
                .completedAtEpochMillis(System.currentTimeMillis())
                .build();
        try {
            messageProducer.sendWorkflowResult(result);
        } catch (Exception e) {
            // 结果通知不应触发昂贵工作流重跑；状态仍可通过查询接口获取。
            log.warn("[MQ Consumer] Failed to publish workflow result: sessionId={}",
                    task.getSessionId(), e);
        }
    }
}
