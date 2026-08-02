package com.tripdesigner.ai.trip.workflow;

import com.tripdesigner.ai.trip.workflow.mapper.WorkflowSessionMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class WorkflowSessionRepositoryImplTest {

    @Test
    void complete_updates_terminal_status_and_timestamp() {
        WorkflowSessionMapper mapper = mock(WorkflowSessionMapper.class);
        WorkflowSessionRepositoryImpl repository = new WorkflowSessionRepositoryImpl(mapper);
        Instant completedAt = Instant.parse("2026-07-30T02:00:00Z");

        repository.complete(42L, completedAt);

        ArgumentCaptor<WorkflowSessionPO> captor = ArgumentCaptor.forClass(WorkflowSessionPO.class);
        verify(mapper).updateById(captor.capture());
        WorkflowSessionPO update = captor.getValue();
        assertEquals(42L, update.getId());
        assertEquals(WorkflowStatus.COMPLETED.name(), update.getStatus());
        assertEquals(completedAt, update.getCompletedAt());
        assertNull(update.getErrorMessage());
    }
}
