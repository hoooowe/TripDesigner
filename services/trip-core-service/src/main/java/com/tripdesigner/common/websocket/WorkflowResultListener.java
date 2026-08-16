package com.tripdesigner.common.websocket;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tripdesigner.common.mq.RabbitMQConfig;
import com.tripdesigner.common.mq.WorkflowResultMessage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 工作流结果监听器。
 *
 * 从 RabbitMQ 消费工作流结果，通过 WebSocket 推送给已连接的前端客户端。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WorkflowResultListener {

    private final WorkflowWebSocketHandler handler;
    private final ObjectMapper objectMapper;
    private final StringRedisTemplate redisTemplate;

    public static final String RESULT_CHANNEL = "trip:workflow:result";

    @Value("${trip.messaging.result-fanout.enabled:false}")
    private boolean resultFanoutEnabled;

    @RabbitListener(queues = RabbitMQConfig.WORKFLOW_RESULT_QUEUE)
    public void onWorkflowResult(WorkflowResultMessage result) {
        log.info("[WS Listener] Received workflow result: sessionId={}, status={}",
                result.getSessionId(), result.getStatus());
        try {
            String json = objectMapper.writeValueAsString(result);
            if (!resultFanoutEnabled) {
                handler.sendResult(String.valueOf(result.getSessionId()), json);
                return;
            }
            try {
                // Rabbit 队列由一个实例消费；Redis Pub/Sub 再广播到所有核心服务实例，
                // 由持有目标 WebSocket 会话的实例完成推送。
                redisTemplate.convertAndSend(RESULT_CHANNEL, json);
            } catch (Exception redisError) {
                log.warn("[WS Listener] Redis fanout unavailable, falling back to local delivery", redisError);
                handler.sendResult(String.valueOf(result.getSessionId()), json);
            }
        } catch (Exception e) {
            log.warn("[WS Listener] Failed to serialize result for sessionId={}", result.getSessionId(), e);
        }
    }
}
