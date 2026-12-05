package com.tripdesigner.trip;

import com.tripdesigner.common.exception.BizException;
import com.tripdesigner.common.response.ResultCode;
import com.tripdesigner.common.security.UserContext;
import com.tripdesigner.common.security.UserContextHolder;
import com.tripdesigner.support.IntegrationTest;
import com.tripdesigner.trip.api.vo.DayOptimizationPreview.Change;
import com.tripdesigner.trip.api.vo.DayOptimizationPreview.Slot;
import com.tripdesigner.trip.api.dto.DayOptimizationTimeWindow;
import com.tripdesigner.trip.application.DayOptimizationStore;
import com.tripdesigner.trip.application.DayOptimizationStore.DaySnapshot;
import com.tripdesigner.trip.application.TripDayAppService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.time.LocalTime;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@TestPropertySource(properties = {"trip.scheduling.enabled=false", "spring.rabbitmq.listener.simple.auto-startup=false"})
class DayOptimizationStoreTest extends IntegrationTest {
    private static final long USER = 74L;
    @Autowired DayOptimizationStore store;
    @Autowired TripDayAppService dayService;
    @Autowired JdbcTemplate jdbc;
    private long trip;
    private long day;
    private long activity;
    private DaySnapshot before;

    @BeforeEach
    void seed() {
        trip = jdbc.queryForObject("INSERT INTO trips(user_id,title) VALUES (?, '测试') RETURNING id", Long.class, USER);
        day = jdbc.queryForObject("INSERT INTO trip_days(trip_id,day_number) VALUES (?,1) RETURNING id", Long.class, trip);
        activity = jdbc.queryForObject("""
                INSERT INTO trip_activities(trip_day_id,name,start_time,end_time)
                VALUES (?, '公园', '09:12:34.123456', '10:30') RETURNING id
                """, Long.class, day);
        before = store.snapshot(USER, trip, day);
    }

    @Test
    void concurrentRetriesOfOnePreviewApplyExactlyOnceEvenAfterExpiry() throws Exception {
        UUID preview = save("展览");
        assertEquals(List.of(true, true), race(preview, preview));
        jdbc.update("UPDATE day_optimization_previews SET expires_at = CURRENT_TIMESTAMP WHERE id = ?", preview);
        store.confirm(USER, trip, day, preview);
        assertEquals(1, version());
        assertTrue(jdbc.queryForObject("SELECT plan IS NULL FROM day_optimization_previews WHERE id = ?",
                Boolean.class, preview));
        assertEquals("09:12:34.123456",
                jdbc.queryForObject("SELECT start_time::text FROM trip_activities WHERE id = ?", String.class, activity));
    }

    @Test
    void concurrentDifferentPreviewsOfTheSameDayCanOnlyApplyOne() throws Exception {
        UUID first = save("展览");
        UUID second = save("艺术馆");
        List<Boolean> results = race(first, second);
        assertEquals(1, results.stream().filter(Boolean::booleanValue).count());
        assertEquals(1, version());
    }

    @Test
    void rejectsExpiredMisboundAndStalePreviews() {
        UUID preview = save("展览");
        assertThrows(BizException.class, () -> store.confirm(USER + 1, trip, day, preview));
        jdbc.update("UPDATE day_optimization_previews SET expires_at = CURRENT_TIMESTAMP WHERE id = ?", preview);
        assertConflict(preview);
        UUID stale = save("展览");
        jdbc.update("INSERT INTO trip_activities(trip_day_id,name) VALUES (?, '临时安排')", day);
        assertConflict(stale);
        assertEquals(0, version());
    }

    @Test
    void refusesToStoreAModelChangeToALockedActivity() {
        BizException error = assertThrows(BizException.class, () -> store.save(USER, trip, before,
                Set.of(activity), List.of(rename("展览")), null));
        assertEquals(ResultCode.COMMON_CONFLICT, error.getResultCode());
        assertEquals(0, version());
    }

    @Test
    void deletingTheDayWhileConfirmingLeavesNoChildActivitiesOrPreviews() throws Exception {
        UUID preview = save("展览");
        CountDownLatch start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var confirm = pool.submit(() -> {
                start.await();
                try {
                    store.confirm(USER, trip, day, preview);
                } catch (BizException error) {
                    assertEquals(ResultCode.TRIP_DAY_NOT_FOUND, error.getResultCode());
                }
                return null;
            });
            var delete = pool.submit(() -> {
                start.await();
                UserContextHolder.set(new UserContext(USER, "user@example.com"));
                try {
                    dayService.delete(trip, day);
                } finally {
                    UserContextHolder.clear();
                }
                return null;
            });
            start.countDown();
            confirm.get(10, TimeUnit.SECONDS);
            delete.get(10, TimeUnit.SECONDS);
        }
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM trip_activities WHERE trip_day_id = ?",
                Integer.class, day));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM day_optimization_previews WHERE day_id = ?",
                Integer.class, day));
    }

    private List<Boolean> race(UUID first, UUID second) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var a = pool.submit(confirmAfter(start, first));
            var b = pool.submit(confirmAfter(start, second));
            start.countDown();
            return List.of(a.get(10, TimeUnit.SECONDS), b.get(10, TimeUnit.SECONDS));
        }
    }

    private Callable<Boolean> confirmAfter(CountDownLatch start, UUID preview) {
        return () -> {
            start.await();
            try {
                store.confirm(USER, trip, day, preview);
                return true;
            } catch (BizException e) {
                assertEquals(ResultCode.COMMON_CONFLICT, e.getResultCode());
                return false;
            }
        };
    }

    private int version() {
        return jdbc.queryForObject("SELECT version FROM trip_activities WHERE id = ?", Integer.class, activity);
    }

    private Change rename(String name) {
        Slot original = Slot.from(before.day().getActivities().getFirst());
        return new Change(activity, original.name(), original,
                new Slot(name, original.startTime(), original.endTime(), original.place()));
    }

    private UUID save(String name) {
        return store.save(USER, trip, before, Set.of(), List.of(rename(name)), null);
    }

    private void assertConflict(UUID id) {
        assertEquals(ResultCode.COMMON_CONFLICT,
                assertThrows(BizException.class, () -> store.confirm(USER, trip, day, id)).getResultCode());
    }

    @Test
    void scopedPreviewPersistsAndRevalidatesBothOriginalAndProposedTimesOnConfirmation() {
        var window = new DayOptimizationTimeWindow(LocalTime.of(9, 0), LocalTime.of(10, 30));
        var change = rename("展览");
        UUID originalOutside = store.save(USER, trip, before, Set.of(), List.of(change), window);
        assertEquals("10:30", jdbc.queryForObject("""
                SELECT plan::jsonb #>> '{timeWindow,endTime}' FROM day_optimization_previews WHERE id = ?
                """, String.class, originalOutside));
        jdbc.update("""
                UPDATE day_optimization_previews SET plan = jsonb_set(plan::jsonb,
                    '{timeWindow,startTime}', '"09:15"'::jsonb)::text WHERE id = ?
                """, originalOutside);
        assertConflict(originalOutside);
        UUID revisedOutside = store.save(USER, trip, before, Set.of(), List.of(change), window);
        jdbc.update("""
                UPDATE day_optimization_previews SET plan = jsonb_set(plan::jsonb,
                    '{changes,0,after,endTime}', '"10:31"'::jsonb)::text WHERE id = ?
                """, revisedOutside);
        assertConflict(revisedOutside);
        assertEquals(0, version());
        UUID valid = store.save(USER, trip, before, Set.of(), List.of(change), window);
        store.confirm(USER, trip, day, valid);
        assertEquals(1, version());
    }

    @Test
    void confirmsLegacyPreviewWithoutTimeWindow() {
        UUID id = save("全天旧预览");
        jdbc.update("UPDATE day_optimization_previews SET plan = (plan::jsonb - 'timeWindow')::text WHERE id = ?", id);
        store.confirm(USER, trip, day, id);
        assertEquals(1, version());
    }
}
