package com.tripdesigner.trip;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tripdesigner.ai.trip.DayOptimizationPlanner;
import com.tripdesigner.ai.trip.DayOptimizationPlanner.Suggestion;
import com.tripdesigner.common.exception.BizException;
import com.tripdesigner.common.security.UserContext;
import com.tripdesigner.common.security.UserContextHolder;
import com.tripdesigner.trip.api.dto.DayOptimizationRequest;
import com.tripdesigner.trip.api.dto.DayOptimizationTimeWindow;
import com.tripdesigner.trip.api.vo.TripActivityVo;
import com.tripdesigner.trip.api.vo.TripDayVo;
import com.tripdesigner.trip.application.DayOptimizationService;
import com.tripdesigner.trip.application.DayOptimizationStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalTime;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DayOptimizationServiceTest {
    private final DayOptimizationStore store = mock(DayOptimizationStore.class);
    private final DayOptimizationPlanner planner = mock(DayOptimizationPlanner.class);
    private final DayOptimizationService service = new DayOptimizationService(store, planner);
    private final DayOptimizationRequest request = new DayOptimizationRequest("推迟下午活动", Set.of(8L), null);
    private final LocalTime booking = LocalTime.of(18, 0);

    @BeforeEach
    void setUp() {
        UserContextHolder.set(new UserContext(1L, "traveler@example.com"));
        var visit = TripActivityVo.builder().id(7L).name("看展").place("展馆")
                .startTime(LocalTime.of(14, 0)).endTime(LocalTime.of(16, 0)).build();
        var dinner = TripActivityVo.builder().id(8L).name("订座").startTime(booking).build();
        var day = TripDayVo.builder().id(2L).activities(List.of(visit, dinner)).build();
        when(store.snapshot(1L, 3L, 2L)).thenReturn(new DayOptimizationStore.DaySnapshot("杭州", day));
    }

    @AfterEach
    void clearUser() {
        UserContextHolder.clear();
    }

    @Test
    void rejectsEvenAValidLookingEditToTheLockedReservation() {
        when(planner.propose(any(), any(), any(), any(), isNull())).thenReturn(
                List.of(new Suggestion(8L, null, booking.plusHours(1), null, null)));
        assertThrows(BizException.class, () -> service.preview(3L, 2L, request));
        verify(store, never()).save(any(), any(), any(), any(), any(), any());
    }

    @Test
    void cannotMoveAnUnlockedActivityAcrossTheLockedDinnerStart() {
        when(planner.propose(any(), any(), any(), any(), isNull())).thenReturn(List.of(
                new Suggestion(7L, null, LocalTime.of(17, 0), LocalTime.of(19, 0), null)));
        assertThrows(BizException.class, () -> service.preview(3L, 2L, request));
        verify(store, never()).save(any(), any(), any(), any(), any(), any());
    }

    @Test
    void allowsAdjacentIntervalsAndKeepsTheRestOfAPartiallySpecifiedChange() {
        when(planner.propose(any(), any(), any(), any(), isNull())).thenReturn(
                List.of(new Suggestion(7L, null, null, booking, null)));
        var changes = service.preview(3L, 2L, request).changes();
        assertEquals(1, changes.size());
        assertEquals("展馆", changes.getFirst().after().place());
        assertEquals(changes.getFirst().before().startTime(), changes.getFirst().after().startTime());
        assertEquals(booking, changes.getFirst().after().endTime());
    }

    @Test
    void aDayWithOnlyLockedActivitiesNeedsNoModelCallOrSave() {
        var noEdits = new DayOptimizationRequest("优化", Set.of(7L, 8L), null);
        var preview = service.preview(3L, 2L, noEdits);
        assertNull(preview.previewId());
        assertTrue(preview.changes().isEmpty());
        verifyNoInteractions(planner);
        verify(store, never()).save(any(), any(), any(), any(), any(), any());
    }

    @Test
    void rejectsIncompleteReversedZeroLengthAndSubMinuteWindowsBeforePlanning() {
        for (var window : List.of(new DayOptimizationTimeWindow(null, booking),
                new DayOptimizationTimeWindow(booking, null), new DayOptimizationTimeWindow(booking, booking),
                new DayOptimizationTimeWindow(booking, LocalTime.NOON),
                new DayOptimizationTimeWindow(LocalTime.NOON.plusNanos(1), booking))) {
            assertThrows(BizException.class, () -> service.preview(3L, 2L, scoped(window)));
        }
        verifyNoInteractions(store, planner);
    }

    @Test
    void halfSpecifiedAndStraddlingActivitiesMakeNoModelCallWhenNoneAreEligible() {
        var window = new DayOptimizationTimeWindow(LocalTime.of(15, 0), booking);
        var preview = service.preview(3L, 2L, scoped(window));
        assertEquals(window, preview.timeWindow());
        assertNull(preview.previewId());
        assertTrue(preview.changes().isEmpty());
        verifyNoInteractions(planner);
    }

    @Test
    void rejectsTheEntireProposalIfEvenOneOriginalActivityHasNoCompleteInterval() {
        var window = new DayOptimizationTimeWindow(LocalTime.NOON, booking);
        when(planner.propose(any(), any(), any(), any(), eq(window))).thenReturn(List.of(
                new Suggestion(7L, "室内展", null, null, null),
                new Suggestion(8L, "提前晚餐", LocalTime.of(16, 30), LocalTime.of(17, 30), null)));
        assertThrows(BizException.class, () -> service.preview(3L, 2L, scoped(window)));
        verify(store, never()).save(any(), any(), any(), any(), any(), any());
    }

    @Test
    void partialTimeEditsMustStillFitAndMayTouchEitherBoundary() {
        var window = new DayOptimizationTimeWindow(LocalTime.NOON, booking);
        when(planner.propose(any(), any(), any(), any(), eq(window))).thenReturn(
                List.of(new Suggestion(7L, null, LocalTime.of(11, 59), null, null)),
                List.of(new Suggestion(7L, null, null, booking.plusMinutes(1), null)),
                List.of(new Suggestion(7L, null, LocalTime.NOON, booking, null)));
        assertThrows(BizException.class, () -> service.preview(3L, 2L, scoped(window)));
        assertThrows(BizException.class, () -> service.preview(3L, 2L, scoped(window)));
        var preview = service.preview(3L, 2L, scoped(window));
        assertEquals(window, preview.timeWindow());
        assertEquals(LocalTime.NOON, preview.changes().getFirst().after().startTime());
        assertEquals(booking, preview.changes().getFirst().after().endTime());
    }

    private DayOptimizationRequest scoped(DayOptimizationTimeWindow window) {
        return new DayOptimizationRequest("调整这个时段", Set.of(), window);
    }

    @Test
    void windowInputUsesStrictMinuteTimes() throws Exception {
        ObjectMapper json = new ObjectMapper().findAndRegisterModules();
        String input = "{\"startTime\":\"%s\",\"endTime\":\"18:00\"}";
        assertEquals(LocalTime.NOON, json.readValue(input.formatted("12:00"), DayOptimizationTimeWindow.class).startTime());
        for (String bad : List.of("24:00", "12:05:30", "12:60", "9:1")) {
            assertThrows(JsonProcessingException.class,
                    () -> json.readValue(input.formatted(bad), DayOptimizationTimeWindow.class));
        }
        assertNull(json.readValue("{\"instruction\":\"全天\"}", DayOptimizationRequest.class).timeWindow());
    }
}
