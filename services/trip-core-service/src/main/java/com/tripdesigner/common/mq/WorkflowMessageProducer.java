package com.tripdesigner.common.mq;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;

/**
 * 工作流消息生产者。
 *
 * 由 Controller 调用，将 LLM 推理任务发送到 RabbitMQ 队列，立即返回。
 * Worker（Consumer）异步消费并执行。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WorkflowMessageProducer {

    private final RabbitTemplate rabbitTemplate;

    /**
     * 发送工作流任务到队列。
     *
     * 消息持久化策略：
     * - 队列 durable=true（见 RabbitMQConfig）
     * - 消息默认持久化（Spring AMQP 默认 MessageDeliveryMode.PERSISTENT）
     *
     * @param task 任务消息
     */
    public void sendWorkflowTask(WorkflowTaskMessage task) {
        log.info("[MQ Producer] Sending workflow task: sessionId={}, user={}",
                task.getSessionId(), task.getUserId());
        rabbitTemplate.convertAndSend(
                RabbitMQConfig.WORKFLOW_EXCHANGE,
                RabbitMQConfig.WORKFLOW_ROUTING_KEY,
                task);
    }

    /**
     * Outbox 发布专用：等待 Broker Publisher Confirm，避免“调用成功但消息未落盘”。
     */
    public void sendWorkflowTaskReliably(WorkflowTaskMessage task) throws Exception {
        sendReliably(RabbitMQConfig.WORKFLOW_EXCHANGE, RabbitMQConfig.WORKFLOW_ROUTING_KEY, task);
    }

    /** Inbox 租约尚未到期时，将重复消息延迟后重新投递。 */
    public void sendWorkflowRetryReliably(WorkflowTaskMessage task) throws Exception {
        sendReliably(RabbitMQConfig.WORKFLOW_RETRY_EXCHANGE,
                RabbitMQConfig.WORKFLOW_RETRY_ROUTING_KEY, task);
    }

    private void sendReliably(String exchange, String routingKey, WorkflowTaskMessage task) throws Exception {
        CorrelationData correlation = new CorrelationData(task.getMessageId());
        rabbitTemplate.convertAndSend(
                exchange,
                routingKey,
                task,
                correlation);

        CorrelationData.Confirm confirm = correlation.getFuture().get(5, TimeUnit.SECONDS);
        if (!confirm.isAck()) {
            throw new IllegalStateException("RabbitMQ rejected workflow event: " + confirm.getReason());
        }
        if (correlation.getReturned() != null) {
            throw new IllegalStateException("workflow event was unroutable: "
                    + correlation.getReturned().getReplyText());
        }
    }

    /**
     * 发送工作流结果通知。
     *
     * 路由键使用 workflow.result.{sessionId}，前端按 sessionId 订阅 WebSocket。
     *
     * @param result 结果消息
     */
    public void sendWorkflowResult(WorkflowResultMessage result) {
        String routingKey = RabbitMQConfig.WORKFLOW_RESULT_ROUTING_KEY + "." + result.getSessionId();
        log.info("[MQ Producer] Sending workflow result: sessionId={}, status={}",
                result.getSessionId(), result.getStatus());
        rabbitTemplate.convertAndSend(
                RabbitMQConfig.WORKFLOW_RESULT_EXCHANGE,
                routingKey,
                result);
    }
}
