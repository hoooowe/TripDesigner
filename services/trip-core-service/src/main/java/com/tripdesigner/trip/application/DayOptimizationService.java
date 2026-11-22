package com.tripdesigner.trip.application;

import com.tripdesigner.ai.trip.DayOptimizationPlanner;
import com.tripdesigner.ai.trip.DayOptimizationPlanner.Suggestion;
import com.tripdesigner.common.exception.BizException;
import com.tripdesigner.common.response.ResultCode;
import com.tripdesigner.common.security.UserContextHolder;
import com.tripdesigner.trip.api.dto.DayOptimizationRequest;
import com.tripdesigner.trip.api.dto.DayOptimizationTimeWindow;
import com.tripdesigner.trip.api.vo.DayOptimizationPreview;
import com.tripdesigner.trip.api.vo.DayOptimizationPreview.Change;
import com.tripdesigner.trip.api.vo.DayOptimizationPreview.Slot;
import com.tripdesigner.trip.api.vo.TripActivityVo;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalTime;
import java.util.*;

@Service
@RequiredArgsConstructor
public class DayOptimizationService {
    private final DayOptimizationStore store;
    private final DayOptimizationPlanner planner;

    public DayOptimizationPreview preview(Long tripId, Long dayId, DayOptimizationRequest request) {
        Long userId = requireUserId();
        DayOptimizationTimeWindow window = request.timeWindow();
        if (window != null && !window.valid()) {
            throw new BizException(ResultCode.COMMON_BAD_REQUEST, "请填写当天的起止时间，精确到分钟，结束须晚于开始。");
        }
        var snapshot = store.snapshot(userId, tripId, dayId);
        Map<Long, Slot> original = new LinkedHashMap<>();
        for (TripActivityVo activity : snapshot.day().getActivities()) {
            original.put(activity.getId(), Slot.from(activity));
        }
        Set<Long> locked = request.lockedActivityIds();
        if (!original.keySet().containsAll(locked)) {
            throw new BizException(ResultCode.COMMON_BAD_REQUEST, "请选择当天仍然存在的活动，再生成预览。");
        }
        Set<Long> editable = new HashSet<>();
        original.forEach((id, slot) -> {
            if (!locked.contains(id) && (window == null || window.contains(slot.startTime(), slot.endTime()))) {
                editable.add(id);
            }
        });
        if (editable.isEmpty()) {
            return new DayOptimizationPreview(null, dayId, List.of(), window);
        }

        // The database snapshot is captured before the model call; confirmation checks it again.
        List<Suggestion> suggestions = planner.propose(snapshot.destination(), snapshot.day(), locked,
                request.instruction().strip(), window);
        List<Change> changes = validateChanges(original, editable, suggestions, window);
        UUID previewId = changes.isEmpty() ? null : store.save(userId, tripId, snapshot, locked, changes, window);
        return new DayOptimizationPreview(previewId, dayId, changes, window);
    }

    public void confirm(Long tripId, Long dayId, UUID previewId) {
        store.confirm(requireUserId(), tripId, dayId, previewId);
    }

    private Long requireUserId() {
        var user = UserContextHolder.get();
        if (user == null) throw new BizException(ResultCode.AUTH_TOKEN_INVALID);
        return user.userId();
    }

    private List<Change> validateChanges(Map<Long, Slot> original, Set<Long> editable, List<Suggestion> suggestions,
                                         DayOptimizationTimeWindow window) {
        if (suggestions == null) throw invalid("缺少调整清单");
        Map<Long, Slot> proposed = new HashMap<>(original);
        Set<Long> seen = new HashSet<>();
        for (Suggestion suggestion : suggestions) {
            if (suggestion == null || !original.containsKey(suggestion.activityId())) throw invalid("包含当天以外的活动");
            Long id = suggestion.activityId();
            if (!editable.contains(id)) throw invalid("包含已锁定或不在所选时段内的活动");
            if (!seen.add(id)) throw invalid("同一活动被调整了多次");
            Slot old = original.get(id);
            Slot updated = new Slot(revisedText(suggestion.name(), old.name()),
                    revisedTime(suggestion.startTime(), old.startTime()), revisedTime(suggestion.endTime(), old.endTime()),
                    revisedText(suggestion.place(), old.place()));
            if (window != null && !window.contains(updated.startTime(), updated.endTime())) {
                throw invalid("调整后的起止时间未完整落在所选时段内");
            }
            if (timeChanged(old, updated) && updated.startTime() != null && updated.endTime() != null
                    && !updated.endTime().isAfter(updated.startTime())) {
                throw invalid("结束时间必须晚于开始时间");
            }
            proposed.put(id, updated);
        }
        List<Change> changes = new ArrayList<>();
        for (var entry : original.entrySet()) {
            Long id = entry.getKey();
            Slot before = entry.getValue();
            Slot after = proposed.get(id);
            if (before.equals(after)) continue;
            if (timeChanged(before, after)) {
                for (var other : proposed.entrySet()) {
                    if (!id.equals(other.getKey()) && overlap(after, other.getValue())
                            > overlap(before, original.get(other.getKey()))) {
                        throw invalid("与「" + other.getValue().name() + "」的时间冲突");
                    }
                }
            }
            changes.add(new Change(id, before.name(), before, after));
        }
        return List.copyOf(changes);
    }

    private static String revisedText(String value, String original) {
        if (value == null || value.equals(original)) return original;
        String trimmed = value.strip();
        if (trimmed.isEmpty() || trimmed.length() > 128) throw invalid("活动名称或地点为空或过长");
        return trimmed;
    }

    private static LocalTime revisedTime(LocalTime value, LocalTime original) {
        if (value == null || value.equals(original)) return original;
        if (value.getSecond() != 0 || value.getNano() != 0) throw invalid("请将活动时间精确到分钟");
        return value;
    }

    private static boolean timeChanged(Slot a, Slot b) {
        return !Objects.equals(a.startTime(), b.startTime()) || !Objects.equals(a.endTime(), b.endTime());
    }

    // A booking with just one known time still occupies that instant. Bookings may meet at an endpoint.
    private static long overlap(Slot a, Slot b) {
        LocalTime aStart = a.startTime() == null ? a.endTime() : a.startTime();
        LocalTime bStart = b.startTime() == null ? b.endTime() : b.startTime();
        if (aStart == null || bStart == null) return 0;
        long start = Math.max(aStart.toNanoOfDay(), bStart.toNanoOfDay());
        long end = Math.min(endExclusive(aStart, a.endTime()), endExclusive(bStart, b.endTime()));
        return Math.max(0, end - start);
    }

    private static long endExclusive(LocalTime start, LocalTime end) {
        if (end == null || start.equals(end)) return start.toNanoOfDay() + 1;
        if (end.isBefore(start)) return LocalTime.MAX.toNanoOfDay() + 1;
        return end.toNanoOfDay();
    }

    private static BizException invalid(String reason) {
        return new BizException(ResultCode.AI_GENERATION_FAILED, "调整建议无效：" + reason + "。请重新生成预览。");
    }
}
