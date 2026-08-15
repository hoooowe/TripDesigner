package com.tripdesigner.common.mq;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;

@ExtendWith(MockitoExtension.class)
class WorkflowMessageProducerTest {

    @Mock
    private RabbitTemplate rabbitTemplate;

    private WorkflowMessageProducer producer;

    @BeforeEach
    void setUp() {
        producer = new WorkflowMessageProducer(rabbitTemplate);
    }

    @Test
    void reliablePublish_returnsOnlyAfterBrokerAck() {
        completeConfirm(true, null);

        assertDoesNotThrow(() -> producer.sendWorkflowTaskReliably(task()));
    }

    @Test
    void reliablePublish_failsWhenBrokerNacksMessage() {
        completeConfirm(false, "disk alarm");

        assertThrows(IllegalStateException.class,
                () -> producer.sendWorkflowTaskReliably(task()));
    }

    private void completeConfirm(boolean ack, String reason) {
        doAnswer(invocation -> {
            CorrelationData correlation = invocation.getArgument(3);
            correlation.getFuture().complete(new CorrelationData.Confirm(ack, reason));
            return null;
        }).when(rabbitTemplate).convertAndSend(
                eq(RabbitMQConfig.WORKFLOW_EXCHANGE),
                eq(RabbitMQConfig.WORKFLOW_ROUTING_KEY),
                any(WorkflowTaskMessage.class),
                any(CorrelationData.class));
    }

    private WorkflowTaskMessage task() {
        return WorkflowTaskMessage.builder()
                .messageId("message-1")
                .sessionId(101L)
                .conversationId(201L)
                .userId(7L)
                .userEmail("user@example.com")
                .userRequest("广州三日游")
                .createdAtEpochMillis(System.currentTimeMillis())
                .build();
    }
}
