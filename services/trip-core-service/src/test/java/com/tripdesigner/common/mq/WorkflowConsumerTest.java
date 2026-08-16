package com.tripdesigner.common.mq;

import com.tripdesigner.ai.trip.agent.WorkflowEngine;
import com.tripdesigner.ai.trip.workflow.WorkflowStatus;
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
        when(inboxService.claim("msg-1")).thenReturn(
                new WorkflowInboxService.ClaimResult(WorkflowInboxService.ClaimOutcome.DUPLICATE, null));

        consumer.handleWorkflowTask(task);

        verifyNoInteractions(workflowEngine, producer);
        verify(businessMetrics).incrementWorkflowDuplicate();
    }

    @Test
    void successfulMessage_isCompletedInInbox() {
        WorkflowTaskMessage task = task();
        when(inboxService.claim("msg-1")).thenReturn(
                new WorkflowInboxService.ClaimResult(WorkflowInboxService.ClaimOutcome.CLAIMED, "token-1"));
        when(inboxService.complete("msg-1", "token-1")).thenReturn(true);
        when(workflowEngine.executeWithExistingSession(7L, "user@example.com", 201L, 101L, "prompt"))
                .thenReturn(new WorkflowEngine.WorkflowResult(101L, 201L, null));

        consumer.handleWorkflowTask(task);

        verify(inboxService).complete("msg-1", "token-1");
        verify(inboxService, never()).fail(any(), any(), any());
        verify(producer).sendWorkflowResult(any(WorkflowResultMessage.class));
    }

    @Test
    void failedMessage_isMarkedFailedAndRejectedToDlq() {
        WorkflowTaskMessage task = task();
        when(inboxService.claim("msg-1")).thenReturn(
                new WorkflowInboxService.ClaimResult(WorkflowInboxService.ClaimOutcome.CLAIMED, "token-1"));
        when(workflowEngine.executeWithExistingSession(any(), any(), any(), any(), any()))
                .thenThrow(new IllegalStateException("LLM failed"));
        when(inboxService.fail("msg-1", "token-1", "LLM failed")).thenReturn(true);

        assertThrows(AmqpRejectAndDontRequeueException.class,
                () -> consumer.handleWorkflowTask(task));

        verify(inboxService).fail("msg-1", "token-1", "LLM failed");
        verify(producer).sendWorkflowResult(any(WorkflowResultMessage.class));
    }

    @Test
    void cancelledWorkflow_isAcknowledgedWithoutDeadLettering() {
        WorkflowTaskMessage task = task();
        when(inboxService.claim("msg-1")).thenReturn(
                new WorkflowInboxService.ClaimResult(WorkflowInboxService.ClaimOutcome.CLAIMED, "token-1"));
        when(workflowEngine.executeWithExistingSession(any(), any(), any(), any(), any()))
                .thenThrow(new IllegalStateException("cancelled"));
        when(workflowEngine.isCancelled(101L)).thenReturn(true);
        when(inboxService.complete("msg-1", "token-1")).thenReturn(true);

        consumer.handleWorkflowTask(task);

        verify(inboxService).complete("msg-1", "token-1");
        verify(inboxService, never()).fail(any(), any(), any());
        verify(producer).sendWorkflowResult(argThat(result ->
                WorkflowStatus.CANCELLED.name().equals(result.getStatus())));
    }

    @Test
    void busyMessage_isDeferredWithoutStartingAnotherWorkflow() throws Exception {
        WorkflowTaskMessage task = task();
        when(inboxService.claim("msg-1")).thenReturn(
                new WorkflowInboxService.ClaimResult(WorkflowInboxService.ClaimOutcome.BUSY, null));

        consumer.handleWorkflowTask(task);

        verify(producer).sendWorkflowRetryReliably(task);
        verifyNoInteractions(workflowEngine);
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
