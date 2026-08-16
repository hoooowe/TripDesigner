package com.tripdesigner.common.mq;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class WorkflowInboxServiceTest {

    private JdbcTemplate jdbcTemplate;
    private WorkflowInboxService service;

    @BeforeEach
    void setUp() {
        jdbcTemplate = mock(JdbcTemplate.class);
        service = new WorkflowInboxService(jdbcTemplate);
        ReflectionTestUtils.setField(service, "maxAttempts", 3);
        ReflectionTestUtils.setField(service, "leaseSeconds", 120);
    }

    @Test
    void firstDelivery_claimsMessage() {
        when(jdbcTemplate.update(anyString(), any(Object[].class))).thenReturn(1);

        assertEquals(WorkflowInboxService.ClaimOutcome.CLAIMED, service.claim("msg-1").outcome());
        verify(jdbcTemplate, never()).queryForObject(anyString(), eq(String.class), any());
    }

    @Test
    void staleProcessingMessage_isReclaimed() {
        when(jdbcTemplate.update(anyString(), any(Object[].class))).thenReturn(0, 1);

        assertEquals(WorkflowInboxService.ClaimOutcome.CLAIMED, service.claim("msg-1").outcome());
    }

    @Test
    void activeProcessingMessage_isReportedBusy() {
        when(jdbcTemplate.update(anyString(), any(Object[].class))).thenReturn(0);
        when(jdbcTemplate.queryForObject(anyString(), eq(String.class), eq("msg-1")))
                .thenReturn("PROCESSING");

        assertEquals(WorkflowInboxService.ClaimOutcome.BUSY, service.claim("msg-1").outcome());
    }

    @Test
    void completedMessage_isDuplicate() {
        when(jdbcTemplate.update(anyString(), any(Object[].class))).thenReturn(0);
        when(jdbcTemplate.queryForObject(anyString(), eq(String.class), eq("msg-1")))
                .thenReturn("COMPLETED");

        assertEquals(WorkflowInboxService.ClaimOutcome.DUPLICATE, service.claim("msg-1").outcome());
    }
}
