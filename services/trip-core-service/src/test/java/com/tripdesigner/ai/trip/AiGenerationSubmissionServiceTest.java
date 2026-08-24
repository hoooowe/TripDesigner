package com.tripdesigner.ai.trip;

import com.tripdesigner.ai.trip.agent.WorkflowEngine;
import com.tripdesigner.ai.trip.agent.WorkflowSessionSetupService;
import com.tripdesigner.common.mq.WorkflowOutboxService;
import com.tripdesigner.common.mq.WorkflowTaskMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AiGenerationSubmissionServiceTest {

    @Mock private AiQuotaGateway quotaGateway;
    @Mock private WorkflowSessionSetupService setupService;
    @Mock private AiGenerationSubmissionRepository submissionRepository;
    @Mock private WorkflowOutboxService outboxService;

    private AiGenerationSubmissionService service;

    @BeforeEach
    void setUp() {
        service = new AiGenerationSubmissionService(
                quotaGateway, setupService, submissionRepository, outboxService);
    }

    @Test
    void submit_reservesQuota_andWritesOutboxInOneUseCase() {
        when(submissionRepository.findByRequestId("req-1")).thenReturn(Optional.empty());
        when(quotaGateway.reserve(7L, "req-1"))
                .thenReturn(new AiQuotaGateway.QuotaReservation("req-1", 19, false));
        when(setupService.setup(7L, null, "广州三日游"))
                .thenReturn(new WorkflowEngine.SetupResult(101L, 201L));

        AiGenerationSubmission result = service.submit(
                7L, "user@example.com", null, "广州三日游", "req-1");

        assertEquals(101L, result.sessionId());
        assertEquals(19, result.quotaRemaining());
        ArgumentCaptor<WorkflowTaskMessage> task = ArgumentCaptor.forClass(WorkflowTaskMessage.class);
        verify(outboxService).enqueue(task.capture());
        assertEquals("req-1", task.getValue().getMessageId());
        assertEquals(101L, task.getValue().getSessionId());
        verify(submissionRepository).save(any(AiGenerationSubmission.class));
        verify(submissionRepository).lockRequestId("req-1");
    }

    @Test
    void submit_returnsExistingSubmission_withoutRepeatingSideEffects() {
        AiGenerationSubmission existing =
                new AiGenerationSubmission("req-1", 7L, 101L, 201L, -1, true);
        when(submissionRepository.findByRequestId("req-1"))
                .thenReturn(Optional.of(existing));

        AiGenerationSubmission result = service.submit(
                7L, "user@example.com", null, "ignored", "req-1");

        assertTrue(result.duplicate());
        verifyNoInteractions(quotaGateway, setupService, outboxService);
        verify(submissionRepository, never()).save(any());
    }

    @Test
    void submit_doesNotCreateSession_whenQuotaReservationFails() {
        when(submissionRepository.findByRequestId("req-1")).thenReturn(Optional.empty());
        when(quotaGateway.reserve(7L, "req-1"))
                .thenThrow(new IllegalStateException("identity unavailable"));

        assertThrows(IllegalStateException.class, () -> service.submit(
                7L, "user@example.com", null, "广州三日游", "req-1"));

        verifyNoInteractions(setupService, outboxService);
        verify(submissionRepository, never()).save(any());
    }
}
