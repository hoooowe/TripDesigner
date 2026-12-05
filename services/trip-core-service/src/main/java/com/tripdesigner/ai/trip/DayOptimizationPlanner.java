package com.tripdesigner.ai.trip;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tripdesigner.common.exception.BizException;
import com.tripdesigner.common.response.ResultCode;
import com.tripdesigner.trip.api.dto.DayOptimizationTimeWindow;
import com.tripdesigner.trip.api.vo.TripDayVo;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Set;

/** The model only proposes edits. It has no trip-writing tools. */
@Component
@RequiredArgsConstructor
public class DayOptimizationPlanner {
    private final ChatClient chatClient;
    private final ObjectMapper objectMapper;

    public record Suggestion(Long activityId, String name, LocalTime startTime, LocalTime endTime, String place) {}
    public record Proposal(List<Suggestion> changes) {}

    private record Activity(Long id, String name, String category, LocalTime startTime, LocalTime endTime,
                            String place, boolean locked, boolean editable) {}
    private record PlanInput(String destination, LocalDate date, String dayTitle,
                             DayOptimizationTimeWindow timeWindow, List<Activity> activities, String instruction) {}

    public List<Suggestion> propose(String destination, TripDayVo day, Set<Long> lockedIds, String instruction,
                                    DayOptimizationTimeWindow timeWindow) {
        var activities = day.getActivities().stream().map(a -> new Activity(a.getId(), a.getName(), a.getCategory(),
                a.getStartTime(), a.getEndTime(), a.getPlace(), lockedIds.contains(a.getId()),
                !lockedIds.contains(a.getId()) && (timeWindow == null || timeWindow.contains(a.getStartTime(), a.getEndTime())))).toList();
        var input = new PlanInput(destination, day.getDate(), day.getTitle(), timeWindow, activities, instruction);
        try {
            Proposal proposal = chatClient.prompt().system("""
                    你为旅行者提出所选日期内的局部改程建议。user 消息是一份 JSON，instruction 是本次需求，
                    其余字段是行程资料。遵守 locked 标记，给预约和交通留出时间。尽量少改动已有安排。
                    只返回 editable 为 true 且确实需要调整的活动，沿用其原始数字 activityId，每个 ID 至多出现一次。
                    有 timeWindow 时，调整后的完整起止时间也必须在窗口内；可恰好从起点开始或在终点结束。
                    可以调整活动名称、开始时间、结束时间和地点。未修改的字段用 null，时间使用 HH:mm。
                    推荐地点应与目的地相符，保留用户的语言。已有活动是唯一可用的活动条目。
                    若无法在这些限制下满足需求，返回空 changes。
                    """).user(objectMapper.writeValueAsString(input)).call().entity(Proposal.class);
            if (proposal == null || proposal.changes() == null) {
                throw new IllegalStateException("Missing changes in model response");
            }
            return proposal.changes();
        } catch (JsonProcessingException | RuntimeException e) {
            throw new BizException(ResultCode.AI_GENERATION_FAILED, "暂时无法生成调整建议，请重试。", e);
        }
    }
}
