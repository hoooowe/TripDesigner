package com.tripdesigner.trip.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tripdesigner.common.exception.BizException;
import com.tripdesigner.common.response.ResultCode;
import com.tripdesigner.trip.api.dto.DayOptimizationTimeWindow;
import com.tripdesigner.trip.api.vo.DayOptimizationPreview.Change;
import com.tripdesigner.trip.api.vo.DayOptimizationPreview.Slot;
import com.tripdesigner.trip.api.vo.TripActivityVo;
import com.tripdesigner.trip.api.vo.TripDayVo;
import com.tripdesigner.trip.domain.Trip;
import com.tripdesigner.trip.domain.TripActivityRepository;
import com.tripdesigner.trip.domain.TripDay;
import com.tripdesigner.trip.domain.TripDayRepository;
import com.tripdesigner.trip.domain.TripRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class DayOptimizationStore {
    public record DaySnapshot(String destination, TripDayVo day) {}
    private record Plan(DaySnapshot before, Set<Long> lockedIds, List<Change> changes,
                        DayOptimizationTimeWindow timeWindow) {}
    private record Stored(String plan, boolean applied, boolean expired) {}

    private final TripRepository trips;
    private final TripDayRepository days;
    private final TripActivityRepository activities;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final TripDetailCacheInvalidator cache;

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public DaySnapshot snapshot(Long userId, Long tripId, Long dayId) {
        Trip trip = trips.findById(tripId).orElseThrow(() -> new BizException(ResultCode.TRIP_NOT_FOUND));
        if (!trip.getUserId().equals(userId)) {
            throw new BizException(ResultCode.TRIP_NOT_OWNER);
        }
        TripDay day = days.findById(dayId).filter(d -> tripId.equals(d.getTripId()))
                .orElseThrow(() -> new BizException(ResultCode.TRIP_DAY_NOT_FOUND));
        List<TripActivityVo> rows = activities.findByTripDayId(dayId).stream().map(TripActivityVo::from).toList();
        return new DaySnapshot(trip.getDestinationName(), TripDayVo.from(day, rows));
    }

    @Transactional
    public UUID save(Long userId, Long tripId, DaySnapshot before, Set<Long> lockedIds, List<Change> changes,
                     DayOptimizationTimeWindow timeWindow) {
        Long dayId = before.day().getId();
        lockItinerary(userId, tripId, dayId);
        requireUnchanged(before, snapshot(userId, tripId, dayId));
        Plan plan = new Plan(before, Set.copyOf(lockedIds), List.copyOf(changes), timeWindow);
        validatePlan(plan);
        UUID id = UUID.randomUUID();
        jdbc.update("""
                DELETE FROM day_optimization_previews
                WHERE day_id = ? AND expires_at <= CURRENT_TIMESTAMP AND applied_at IS NULL
                """, dayId);
        jdbc.update("""
                INSERT INTO day_optimization_previews(id, user_id, trip_id, day_id, plan) VALUES (?, ?, ?, ?, ?)
                """, id, userId, tripId, dayId, encode(plan));
        return id;
    }

    @Transactional
    public void confirm(Long userId, Long tripId, Long dayId, UUID previewId) {
        lockItinerary(userId, tripId, dayId);
        Stored stored = jdbc.query("""
                SELECT plan, applied_at IS NOT NULL AS applied, expires_at <= clock_timestamp() AS expired
                FROM day_optimization_previews
                WHERE id = ? AND user_id = ? AND trip_id = ? AND day_id = ? FOR UPDATE
                """, (rs, row) -> new Stored(rs.getString("plan"), rs.getBoolean("applied"), rs.getBoolean("expired")),
                previewId, userId, tripId, dayId).stream().findFirst()
                .orElseThrow(() -> conflict("预览不存在或已过期，请重新生成"));
        if (stored.applied()) return;
        if (stored.expired()) throw conflict("预览已过期，请重新生成");

        Plan plan = decode(stored.plan());
        requireUnchanged(plan.before(), snapshot(userId, tripId, dayId));
        validatePlan(plan);
        for (Change change : plan.changes()) {
            if (!change.before().equals(change.after())) {
                apply(dayId, change);
            }
        }
        jdbc.update("UPDATE day_optimization_previews SET applied_at = CURRENT_TIMESTAMP, plan = NULL WHERE id = ?",
                previewId);
        cache.evictAfterCommit(tripId);
    }

    private void lockItinerary(Long userId, Long tripId, Long dayId) {
        List<Long> owned = jdbc.queryForList("""
                SELECT d.id FROM trips t JOIN trip_days d ON d.trip_id = t.id
                WHERE t.id = ? AND t.user_id = ? AND d.id = ?
                FOR SHARE OF t FOR UPDATE OF d
                """, Long.class, tripId, userId, dayId);
        if (owned.isEmpty()) throw new BizException(ResultCode.TRIP_DAY_NOT_FOUND);
        // The day lock excludes new child inserts. Also lock each existing child against direct CRUD.
        jdbc.queryForList("SELECT id FROM trip_activities WHERE trip_day_id = ? ORDER BY id FOR UPDATE",
                Long.class, dayId);
    }

    private void validatePlan(Plan plan) {
        DayOptimizationTimeWindow window = plan.timeWindow();
        if (window != null && !window.valid()) throw conflict("预览的调整时段无效，请重新生成");
        Map<Long, TripActivityVo> byId = plan.before().day().getActivities().stream()
                .collect(Collectors.toMap(TripActivityVo::getId, Function.identity()));
        if (!byId.keySet().containsAll(plan.lockedIds())) {
            throw conflict("锁定活动不属于这个行程日");
        }
        Set<Long> changed = new HashSet<>();
        for (Change change : plan.changes()) {
            TripActivityVo row = byId.get(change.activityId());
            if (row == null || plan.lockedIds().contains(change.activityId()) || !changed.add(change.activityId())) {
                throw conflict("预览包含重复、跨日或已锁定的活动");
            }
            Slot expected = Slot.from(row);
            if (!expected.equals(change.before()) || change.after() == null) {
                throw conflict("预览与原活动不一致，请重新生成");
            }
            Slot after = change.after();
            if (window != null && (!window.contains(expected.startTime(), expected.endTime())
                    || !window.contains(after.startTime(), after.endTime()))) {
                throw conflict("活动超出预览的调整时段，请重新生成");
            }
        }
    }

    private void apply(Long dayId, Change change) {
        Slot next = change.after();
        int count = jdbc.update("""
                UPDATE trip_activities SET name = ?, start_time = ?, end_time = ?, place = ?,
                    version = version + 1, updated_at = CURRENT_TIMESTAMP
                WHERE id = ? AND trip_day_id = ?
                """, next.name(), next.startTime(), next.endTime(), next.place(),
                change.activityId(), dayId);
        if (count != 1) throw conflict("活动已变更，请重新生成预览");
    }

    private void requireUnchanged(DaySnapshot before, DaySnapshot current) {
        if (!before.equals(current)) throw conflict("目的地或当天行程已变更，请重新生成预览");
    }

    private BizException conflict(String message) {
        return new BizException(ResultCode.COMMON_CONFLICT, message);
    }

    private String encode(Plan plan) {
        try {
            return json.writeValueAsString(plan);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("无法保存行程预览", e);
        }
    }

    private Plan decode(String plan) {
        try {
            return json.readValue(plan, Plan.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("无法读取行程预览", e);
        }
    }
}
