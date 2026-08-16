package com.tripdesigner.common.mq;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WorkflowOutboxClaimServiceTest {

    @Mock private JdbcTemplate jdbcTemplate;

    @Test
    void claimBatch_assignsFencingTokenInShortDatabaseStep() {
        WorkflowOutboxClaimService service = new WorkflowOutboxClaimService(jdbcTemplate);
        when(jdbcTemplate.query(anyString(), any(org.springframework.jdbc.core.RowMapper.class),
                any(), anyInt()))
                .thenReturn(List.of(new WorkflowOutboxEvent("event-1", "{}", 2, null)));
        when(jdbcTemplate.update(anyString(), any(Object[].class))).thenReturn(1);

        List<WorkflowOutboxEvent> claimed = service.claimBatch(20, 300);

        assertEquals(1, claimed.size());
        assertEquals("event-1", claimed.getFirst().eventId());
        assertNotNull(claimed.getFirst().claimToken());
    }
}
