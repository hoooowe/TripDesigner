package com.tripdesigner.ai.trip;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ToolExecutionServiceTest {

    @Mock private JdbcTemplate jdbcTemplate;

    @AfterEach
    void clearContext() {
        AgentExecutionContextHolder.clear();
    }

    @Test
    void execute_withoutWorkflowContext_runsActionWithoutLedger() {
        ToolExecutionService service = new ToolExecutionService(jdbcTemplate);

        assertEquals("ok", service.execute("createTrip", "args", () -> "ok"));

        verifyNoInteractions(jdbcTemplate);
    }

    @Test
    void execute_withWorkflowContext_claimsAndCompletesLedger() {
        ToolExecutionService service = new ToolExecutionService(jdbcTemplate);
        AgentExecutionContextHolder.set(12L, "planner");
        when(jdbcTemplate.update(anyString(), any(Object[].class))).thenReturn(1);
        AtomicInteger calls = new AtomicInteger();

        String result = service.execute("createTrip", "canonical", () -> {
            calls.incrementAndGet();
            return "Trip created: ID=99";
        });

        assertEquals("Trip created: ID=99", result);
        assertEquals(1, calls.get());
    }
}
