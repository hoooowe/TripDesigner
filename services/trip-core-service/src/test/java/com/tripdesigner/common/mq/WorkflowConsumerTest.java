package com.tripdesigner.common.mq;

import com.tripdesigner.ai.trip.agent.WorkflowEngine;
import com.tripdesigner.common.observability.BusinessMetrics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class WorkflowConsumerTest {

    @Mock private WorkflowEngine workflowEngine;
    @Mock private WorkflowMessageProducer producer;
    @Mock private WorkflowInboxService inboxService;
    @Mock private BusinessMetrics businessMetrics;

    private WorkflowConsumer consumer;

    @BeforeEach
    void setUp() {
        consumer = new WorkflowConsumer(workflowEngine, producer, inboxService, businessMetrics);
    }

    @Test
    void duplicateMessage_isAcknowledgedWithoutExecutingWorkflow() {
        WorkflowTaskMessage task = task();
        when(inboxService.claim("msg-1")).thenReturn(false);

        consumer.handleWorkflowTask(task);

        verifyNoInteractions(workflowEngine, producer);
        verify(businessMetrics).incrementWorkflowDuplicate();
    }

    @Test
    void successfulMessage_isCompletedInInbox() {
        WorkflowTaskMessage task = task();
        when(inboxService.claim("msg-1")).thenReturn(true);
        when(workflowEngine.executeWithExistingSession(7L, "user@example.com", 201L, 101L, "prompt"))
                .thenReturn(new WorkflowEngine.WorkflowResult(101L, 201L, null));

        consumer.handleWorkflowTask(task);

        verify(inboxService).complete("msg-1");
        verify(inboxService, never()).fail(any(), any());
        verify(producer).sendWorkflowResult(any(WorkflowResultMessage.class));
    }

    @Test
    void failedMessage_isMarkedFailedAndRejectedToDlq() {
        WorkflowTaskMessage task = task();
        when(inboxService.claim("msg-1")).thenReturn(true);
        when(workflowEngine.executeWithExistingSession(any(), any(), any(), any(), any()))
                .thenThrow(new IllegalStateException("LLM failed"));

        assertThrows(AmqpRejectAndDontRequeueException.class,
                () -> consumer.handleWorkflowTask(task));

        verify(inboxService).fail("msg-1", "LLM failed");
        verify(producer).sendWorkflowResult(any(WorkflowResultMessage.class));
    }

    private WorkflowTaskMessage task() {
        return WorkflowTaskMessage.builder()
                .messageId("msg-1")
                .sessionId(101L)
                .conversationId(201L)
                .userId(7L)
                .userEmail("user@example.com")
                .userRequest("prompt")
                .createdAtEpochMillis(System.currentTimeMillis())
                .build();
    }
}
