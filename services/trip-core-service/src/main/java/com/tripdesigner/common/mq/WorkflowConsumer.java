package com.tripdesigner.common.mq;

import com.tripdesigner.ai.trip.agent.WorkflowEngine;
import com.tripdesigner.ai.trip.workflow.WorkflowStatus;
import com.tripdesigner.common.security.UserContext;
import com.tripdesigner.common.security.UserContextHolder;
import com.tripdesigner.common.observability.BusinessMetrics;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

import java.time.Duration;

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

    @RabbitListener(queues = RabbitMQConfig.WORKFLOW_QUEUE, concurrency = "1-4")
    public void handleWorkflowTask(WorkflowTaskMessage task) {
        String messageId = task.getMessageId() != null
                ? task.getMessageId()
                : "legacy-workflow-" + task.getSessionId();
        if (!inboxService.claim(messageId)) {
            businessMetrics.incrementWorkflowDuplicate();
            log.info("[MQ Consumer] Duplicate workflow task ignored: messageId={}, sessionId={}",
                    messageId, task.getSessionId());
            return;
        }

        long startTime = System.currentTimeMillis();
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
            safeSendResult(task, WorkflowStatus.COMPLETED.name(), null, tripId);
            inboxService.complete(messageId);
            businessMetrics.recordWorkflowExecution(
                    Duration.ofMillis(System.currentTimeMillis() - startTime), "completed");
            log.info("[MQ Consumer] Workflow completed: sessionId={}, durationMs={}",
                    task.getSessionId(), System.currentTimeMillis() - startTime);
        } catch (Exception e) {
            log.error("[MQ Consumer] Workflow failed: sessionId={}, durationMs={}",
                    task.getSessionId(), System.currentTimeMillis() - startTime, e);
            inboxService.fail(messageId, e.getMessage());
            businessMetrics.recordWorkflowExecution(
                    Duration.ofMillis(System.currentTimeMillis() - startTime), "failed");
            safeSendResult(task, WorkflowStatus.FAILED.name(), e.getMessage(), null);
            // 明确拒绝且不重入主队列，由 DLX 转入 workflow.dlq 等待人工重放。
            throw new AmqpRejectAndDontRequeueException(
                    "workflow execution failed: " + messageId, e);
        } finally {
            UserContextHolder.clear();
        }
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
