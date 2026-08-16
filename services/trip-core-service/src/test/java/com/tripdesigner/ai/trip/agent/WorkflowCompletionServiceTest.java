package com.tripdesigner.ai.trip.agent;

import com.tripdesigner.ai.trip.workflow.WorkflowSessionRepository;
import com.tripdesigner.conversation.api.dto.AddMessageRequest;
import com.tripdesigner.conversation.application.ConversationAppService;
import com.tripdesigner.conversation.domain.ConversationRole;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.springframework.jdbc.core.JdbcTemplate;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class WorkflowCompletionServiceTest {

    @Mock private ConversationAppService conversationAppService;
    @Mock private WorkflowSessionRepository sessionRepository;
    @Mock private JdbcTemplate jdbcTemplate;

    @Test
    void complete_writesResultAndMarksSessionInOneServiceBoundary() {
        WorkflowCompletionService service =
                new WorkflowCompletionService(conversationAppService, sessionRepository, jdbcTemplate);
        org.mockito.Mockito.when(jdbcTemplate.update(org.mockito.ArgumentMatchers.anyString(), eq(7L)))
                .thenReturn(1);
        org.mockito.Mockito.when(sessionRepository.complete(eq(7L), any(Instant.class)))
                .thenReturn(true);

        service.complete(7L, 8L, "summary", "metadata");

        ArgumentCaptor<AddMessageRequest> request = ArgumentCaptor.forClass(AddMessageRequest.class);
        verify(conversationAppService).addMessage(eq(8L), request.capture());
        assertEquals(ConversationRole.ASSISTANT, request.getValue().getRole());
        assertEquals("summary", request.getValue().getContent());
        assertEquals("metadata", request.getValue().getMetadata());
        verify(sessionRepository).complete(eq(7L), any(Instant.class));
    }
}
