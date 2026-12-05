package com.tripdesigner.ai.trip;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tripdesigner.common.exception.BizException;
import com.tripdesigner.trip.api.dto.DayOptimizationTimeWindow;
import com.tripdesigner.trip.api.vo.TripActivityVo;
import com.tripdesigner.trip.api.vo.TripDayVo;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;

import java.time.LocalTime;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class DayOptimizationPlannerTest {
    private final TripDayVo day = TripDayVo.builder().dayNumber(1).activities(List.of(
            TripActivityVo.builder().id(4L).name("散步").build(),
            TripActivityVo.builder().id(5L).name("晚餐").place("已订餐厅").notes("私人订单号").build())).build();

    @Test
    void suppliesReservationAndReadsStructuredModelResponseThroughChatClient() {
        ChatModel model = prompt -> {
            String input = prompt.getUserMessage().getText();
            assertTrue(input.contains("苏州"));
            assertTrue(input.contains("已订餐厅"));
            assertTrue(input.contains("\"locked\":true"));
            assertFalse(input.contains("私人订单号"));
            return reply("""
                    {"changes":[{"activityId":4,"name":"参观博物馆","startTime":"14:30","place":"苏州博物馆"}]}
                    """);
        };
        var planner = new DayOptimizationPlanner(ChatClient.create(model), new ObjectMapper().findAndRegisterModules());
        var suggestions = planner.propose("苏州", day, Set.of(5L), "下午改去室内", null);
        assertEquals(List.of(new DayOptimizationPlanner.Suggestion(4L, "参观博物馆",
                LocalTime.of(14, 30), null, "苏州博物馆")), suggestions);
    }

    @Test
    void unusableModelResponseFailsWithoutInventingChanges() {
        var planner = new DayOptimizationPlanner(ChatClient.create(prompt -> reply("今天无法生成建议")),
                new ObjectMapper().findAndRegisterModules());
        assertThrows(BizException.class, () -> planner.propose("苏州", day, Set.of(), "调整时间", null));
    }

    @Test
    void promptMarksOnlyFullyContainedUnlockedActivitiesAsEditable() {
        var window = new DayOptimizationTimeWindow(LocalTime.NOON, LocalTime.of(18, 0));
        var timedDay = TripDayVo.builder().activities(List.of(
                activity(1, "12:00", "18:00"), activity(2, "11:59", "14:00"),
                activity(3, "14:00", null), activity(4, "13:00", "15:00"))).build();
        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
        ChatModel model = prompt -> {
            var input = assertDoesNotThrow(() -> mapper.readTree(prompt.getUserMessage().getText()));
            assertEquals("12:00", input.at("/timeWindow/startTime").asText());
            assertEquals("18:00", input.at("/timeWindow/endTime").asText());
            assertTrue(input.at("/activities/0/editable").asBoolean());
            assertFalse(input.at("/activities/1/editable").asBoolean());
            assertFalse(input.at("/activities/2/editable").asBoolean());
            assertFalse(input.at("/activities/3/editable").asBoolean());
            assertTrue(input.at("/activities/3/locked").asBoolean());
            return reply("{\"changes\":[]}");
        };
        var planner = new DayOptimizationPlanner(ChatClient.create(model), mapper);
        assertTrue(planner.propose("苏州", timedDay, Set.of(4L), "调整", window).isEmpty());
    }

    private TripActivityVo activity(long id, String start, String end) {
        return TripActivityVo.builder().id(id).name("活动 " + id)
                .startTime(LocalTime.parse(start)).endTime(end == null ? null : LocalTime.parse(end)).build();
    }

    private static ChatResponse reply(String text) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(text))));
    }
}
