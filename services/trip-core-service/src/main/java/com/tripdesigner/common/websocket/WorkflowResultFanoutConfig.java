package com.tripdesigner.common.websocket;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

import java.nio.charset.StandardCharsets;

/** Redis Pub/Sub 到本实例 WebSocket 会话的扇出桥。 */
@Slf4j
@Configuration
@ConditionalOnProperty(prefix = "trip.messaging.result-fanout", name = "enabled", havingValue = "true")
public class WorkflowResultFanoutConfig {

    @Bean
    public RedisMessageListenerContainer workflowResultListenerContainer(
            RedisConnectionFactory connectionFactory,
            ObjectMapper objectMapper,
            WorkflowWebSocketHandler handler) {
        RedisMessageListenerContainer container = new RedisMessageListenerContainer();
        container.setConnectionFactory(connectionFactory);
        container.addMessageListener((message, pattern) -> {
            String json = new String(message.getBody(), StandardCharsets.UTF_8);
            try {
                JsonNode root = objectMapper.readTree(json);
                JsonNode sessionId = root.get("sessionId");
                if (sessionId == null || sessionId.isNull()) {
                    log.warn("[WS Fanout] Ignored result without sessionId");
                    return;
                }
                handler.sendResult(sessionId.asText(), json);
            } catch (Exception e) {
                log.warn("[WS Fanout] Invalid workflow result payload", e);
            }
        }, new ChannelTopic(WorkflowResultListener.RESULT_CHANNEL));
        return container;
    }
}
