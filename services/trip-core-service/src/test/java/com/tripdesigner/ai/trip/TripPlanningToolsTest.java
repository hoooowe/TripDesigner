package com.tripdesigner.ai.trip;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tripdesigner.ai.trip.agent.WorkflowEngine;
import com.tripdesigner.common.security.UserContext;
import com.tripdesigner.common.security.UserContextHolder;
import com.tripdesigner.trip.api.vo.TripDayVo;
import com.tripdesigner.trip.api.vo.TripVo;
import com.tripdesigner.trip.application.TripAppService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

class TripPlanningToolsTest {

    private TripPlanningTools tools;
    private TripAppService tripService;
    private WorkflowEngine workflowEngine;
    private ToolExecutionService toolExecutionService;

    @BeforeEach
    void setUp() {
        tripService = mock(TripAppService.class);
        workflowEngine = mock(WorkflowEngine.class);
        toolExecutionService = mock(ToolExecutionService.class);
        when(toolExecutionService.execute(anyString(), anyString(), any()))
                .thenAnswer(invocation -> ((java.util.function.Supplier<String>) invocation.getArgument(2)).get());
        tools = new TripPlanningTools(tripService, new ObjectMapper(), toolExecutionService, workflowEngine);
    }

    @AfterEach
    void tearDown() {
        UserContextHolder.clear();
    }

    @Test
    void createTrip_calls_service_with_correct_params() {
        UserContextHolder.set(new UserContext(1L, "test@example.com"));

        TripVo mockTrip = TripVo.builder()
                .id(200L).title("Tokyo Trip").destinationName("Tokyo")
                .startDate(LocalDate.of(2025, 6, 1)).endDate(LocalDate.of(2025, 6, 5))
                .budget(5000).status("DRAFT")
                .createdAt(Instant.now()).updatedAt(Instant.now())
                .build();
        when(tripService.createForUser(anyLong(), anyString(), anyString(), anyString(),
                any(LocalDate.class), any(LocalDate.class), any(Integer.class))).thenReturn(mockTrip);

        String result = tools.createTrip("Tokyo Trip", "Tokyo",
                LocalDate.of(2025, 6, 1), LocalDate.of(2025, 6, 5), 5000, "A short trip");

        assertTrue(result.contains("Trip created"));
        assertTrue(result.contains("ID=200"));
        verify(tripService).createForUser(eq(1L), eq("Tokyo Trip"), eq("A short trip"),
                eq("Tokyo"), eq(LocalDate.of(2025, 6, 1)), eq(LocalDate.of(2025, 6, 5)), eq(5000));
    }

    @Test
    void createTrip_returns_error_message_on_failure() {
        UserContextHolder.set(new UserContext(1L, "test@example.com"));

        when(tripService.createForUser(anyLong(), anyString(), anyString(), anyString(),
                any(LocalDate.class), any(LocalDate.class), any(Integer.class)))
                .thenThrow(new RuntimeException("DB error"));

        String result = tools.createTrip("Bad Trip", "Nowhere",
                LocalDate.of(2025, 1, 1), LocalDate.of(2025, 1, 2), 0, null);

        assertTrue(result.contains("Error creating trip"));
    }

    @Test
    void addTripDay_calls_service_with_correct_params() {
        UserContextHolder.set(new UserContext(1L, "test@example.com"));

        TripDayVo day = TripDayVo.builder()
                .id(300L)
                .dayNumber(1)
                .date(LocalDate.of(2025, 6, 1))
                .title("Day 1")
                .description("First day")
                .build();
        when(tripService.findOrCreateDayForTrip(
                100L, 1L, 1, LocalDate.of(2025, 6, 1), "Day 1", "First day"))
                .thenReturn(day);

        String result = tools.addTripDay(100L, 1, LocalDate.of(2025, 6, 1), "Day 1", "First day");

        assertTrue(result.contains("ID=300"));
        verify(tripService).findOrCreateDayForTrip(eq(100L), eq(1L), eq(1),
                eq(LocalDate.of(2025, 6, 1)), eq("Day 1"), eq("First day"));
    }
}
