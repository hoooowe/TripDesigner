package com.tripdesigner.trip;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tripdesigner.ai.trip.DayOptimizationPlanner;
import com.tripdesigner.ai.trip.DayOptimizationPlanner.Suggestion;
import com.tripdesigner.common.response.ResultCode;
import com.tripdesigner.common.security.JwtUtil;
import com.tripdesigner.support.IntegrationTest;
import com.tripdesigner.trip.api.dto.DayOptimizationTimeWindow;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalTime;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureMockMvc
@TestPropertySource(properties = {"trip.scheduling.enabled=false", "spring.rabbitmq.listener.simple.auto-startup=false"})
class DayOptimizationIntegrationTest extends IntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @Autowired JwtUtil jwt;
    @MockBean DayOptimizationPlanner planner;

    private static final long OWNER = 72L;
    private static final String REQUEST = "下午下雨，改去室内。晚餐已订。";
    private static final DayOptimizationTimeWindow AFTERNOON = new DayOptimizationTimeWindow(LocalTime.NOON, LocalTime.of(18, 0));
    private long trip;
    private long day;
    private long morning;
    private long afternoon;
    private long dinner;
    private long tomorrow;
    private String route;
    private String authorization;

    @BeforeEach
    void seedItinerary() {
        trip = jdbc.queryForObject("""
                INSERT INTO trips (user_id,title,destination_name,start_date,end_date)
                VALUES (?, '苏州两日游','苏州','2027-03-18','2027-03-19') RETURNING id
                """, Long.class, OWNER);
        day = addDay(1, "2027-03-18");
        long secondDay = addDay(2, "2027-03-19");
        morning = addActivity(day, "早茶", "08:00", "09:00", 1);
        afternoon = addActivity(day, "户外散步", "14:00", "16:00", 2);
        dinner = addActivity(day, "预订晚餐", "18:00", "19:00", 3);
        tomorrow = addActivity(secondDay, "第二天的活动", "09:00", "10:00", 1);
        route = "/trips/" + trip + "/days/" + day + "/optimization";
        authorization = "Bearer " + jwt.generateAccessToken(OWNER, "traveler@example.com");
    }

    @Test
    void previewThenConfirmAppliesOnlyTheDisplayedChange() throws Exception {
        var before = allActivities();
        var daysBefore = jdbc.queryForList("SELECT * FROM trip_days WHERE trip_id = ? ORDER BY day_number", trip);
        var dinnerBefore = row(dinner);
        var tomorrowBefore = row(tomorrow);
        var morningBefore = row(morning);
        suggest(List.of(new Suggestion(afternoon, "参观博物馆", LocalTime.of(14, 30), LocalTime.of(16, 30), "苏州博物馆")));

        JsonNode preview = preview();
        assertEquals(0, preview.required("code").asInt(), preview.toString());
        JsonNode data = preview.required("data");
        assertEquals(day, data.required("dayId").asLong());
        assertEquals(1, data.required("changes").size());
        JsonNode change = data.required("changes").get(0);
        assertEquals(afternoon, change.required("activityId").asLong());
        assertEquals("户外散步", change.required("before").required("name").asText());
        JsonNode proposed = change.required("after");
        assertEquals("参观博物馆", proposed.required("name").asText());
        assertEquals("苏州博物馆", proposed.required("place").asText());
        assertEquals(LocalTime.of(14, 30), LocalTime.parse(proposed.required("startTime").asText()));
        assertEquals(LocalTime.of(16, 30), LocalTime.parse(proposed.required("endTime").asText()));
        assertEquals(before, allActivities(), "preview must leave all persisted activities intact");
        assertEquals(daysBefore, jdbc.queryForList("SELECT * FROM trip_days WHERE trip_id = ? ORDER BY day_number", trip));

        JsonNode confirmed = confirm(data.required("previewId").asText());
        assertEquals(0, confirmed.required("code").asInt(), confirmed.toString());
        var actual = row(afternoon);
        assertEquals(proposed.required("name").asText(), actual.get("name"));
        assertEquals("14:30:00", actual.get("start_time").toString());
        assertEquals("16:30:00", actual.get("end_time").toString());
        assertEquals(proposed.required("place").asText(), actual.get("place"));
        assertEquals(dinnerBefore, row(dinner));
        assertEquals(tomorrowBefore, row(tomorrow));
        assertEquals(morningBefore, row(morning));
        assertEquals(daysBefore.get(1), jdbc.queryForMap("SELECT * FROM trip_days WHERE trip_id = ? AND day_number = 2", trip));
        assertEquals(before.size(), allActivities().size());
    }

    @Test
    void staleConfirmationDoesNotApplyAnyOfTheProposedChanges() throws Exception {
        suggest(List.of(
                new Suggestion(morning, "调整早茶", LocalTime.of(8, 30), LocalTime.of(9, 30), "茶馆"),
                new Suggestion(afternoon, "书店", LocalTime.of(14, 0), LocalTime.of(16, 0), "书店")));
        JsonNode preview = preview();
        assertEquals(0, preview.required("code").asInt(), preview.toString());
        JsonNode data = preview.required("data");
        assertEquals(2, data.required("changes").size());
        jdbc.update("UPDATE trip_activities SET notes = '已在另一窗口编辑', version = version + 1 WHERE id = ?", afternoon);
        var afterManualEdit = allActivities();

        JsonNode rejected = confirm(data.required("previewId").asText());
        assertEquals(409, rejected.required("code").asInt(), rejected.toString());
        assertEquals(afterManualEdit, allActivities());
    }

    @Test
    void modelCannotIncludeAnActivityFromTomorrowInTodaysProposal() throws Exception {
        var before = allActivities();
        suggest(List.of(
                new Suggestion(afternoon, "参观博物馆", LocalTime.of(14, 0), LocalTime.of(16, 0), "博物馆"),
                new Suggestion(tomorrow, "跨日替换", LocalTime.of(9, 0), LocalTime.of(10, 0), "车站")));
        JsonNode rejected = preview();
        assertNotEquals(0, rejected.required("code").asInt(), rejected.toString());
        assertTrue(rejected.path("data").path("previewId").isMissingNode());
        assertEquals(before, allActivities());
    }

    @Test
    void afternoonPreviewAndConfirmationPreserveEveryUntouchedRow() throws Exception {
        long noon = addActivity(day, "午餐", "12:00", "12:30", 4);
        long booked = addActivity(day, "已预约展览", "13:00", "13:30", 5);
        long closing = addActivity(day, "闭馆前参观", "17:30", "18:00", 6);
        addActivity(day, "午前跨界", "11:50", "12:10", 7);
        addActivity(day, "傍晚跨界", "17:55", "18:05", 8);
        addActivity(day, "待定开始", null, "15:00", 9);
        addActivity(day, "待定结束", "15:00", null, 10);
        addActivity(day, "全天待定", null, null, 11);
        jdbc.update("UPDATE trip_activities SET start_time='14:00', end_time='16:00' WHERE id=?", tomorrow);
        var locks = Set.of(booked);
        var edited = Set.of(noon, afternoon, closing);
        var before = allActivities();
        var protectedBefore = untouchedActivities(edited);
        var otherDays = jdbc.queryForList("SELECT * FROM trip_days WHERE trip_id = ? AND id <> ? ORDER BY id", trip, day);
        suggest(locks, AFTERNOON, List.of(
                new Suggestion(noon, "室内午餐", LocalTime.NOON, LocalTime.of(12, 30), "餐厅"),
                new Suggestion(afternoon, "参观博物馆", LocalTime.of(14, 10), LocalTime.of(15, 50), "博物馆"),
                new Suggestion(closing, "展览收尾", LocalTime.of(17, 30), LocalTime.of(18, 0), "展厅")));

        JsonNode preview = preview(locks, AFTERNOON);
        assertEquals(0, preview.required("code").asInt(), preview.toString());
        var data = preview.required("data");
        var window = data.required("timeWindow");
        assertEquals("12:00", window.required("startTime").asText());
        assertEquals("18:00", window.required("endTime").asText());
        var changes = data.required("changes");
        assertEquals(3, changes.size());
        var actualIds = new HashSet<Long>();
        for (JsonNode change : changes) {
            actualIds.add(change.required("activityId").asLong());
        }
        assertEquals(edited, actualIds);
        assertEquals(before, allActivities());
        JsonNode confirmed = confirm(data.required("previewId").asText());
        assertEquals(0, confirmed.required("code").asInt(), confirmed.toString());
        for (JsonNode change : changes) {
            var activity = row(change.required("activityId").asLong());
            var after = change.required("after");
            assertEquals(after.required("name").asText(), activity.get("name"));
            assertEquals(after.required("place").asText(), activity.get("place"));
            assertEquals(LocalTime.parse(after.required("startTime").asText()), LocalTime.parse(activity.get("start_time").toString()));
            assertEquals(LocalTime.parse(after.required("endTime").asText()), LocalTime.parse(activity.get("end_time").toString()));
        }
        assertEquals(protectedBefore, untouchedActivities(edited));
        assertEquals(otherDays, jdbc.queryForList("SELECT * FROM trip_days WHERE trip_id = ? AND id <> ? ORDER BY id", trip, day));
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({
            "original entirely before noon, 10:00, 11:00, 12:10, 12:30",
            "original entirely after window, 19:00, 20:00, 12:10, 12:30",
            "original starts before noon, 11:59, 12:30, 12:00, 12:30",
            "original ends after window, 17:30, 18:01, 17:30, 18:00",
            "original start unknown, , 12:30, 12:00, 12:30",
            "original end unknown, 17:30, , 17:30, 18:00",
            "new start outside window, 12:10, 12:30, 11:59, 12:30",
            "new end outside window, 17:30, 17:50, 17:30, 18:01"
    })
    void rejectsWholePreviewWhenOneSuggestionViolatesTheWindow(String scenario, String oldStart, String oldEnd,
                                                               String newStart, String newEnd) throws Exception {
        // Leave room outside the window so the out-of-bounds results could otherwise be scheduled.
        jdbc.update("UPDATE trip_activities SET start_time='21:00', end_time='22:00' WHERE id=?", dinner);
        long target = addActivity(day, "待检验的活动", oldStart, oldEnd, 4);
        var locks = Set.<Long>of();
        var before = allActivities();
        suggest(locks, AFTERNOON, List.of(
                new Suggestion(afternoon, "范围内的调整", LocalTime.of(14, 0), LocalTime.of(16, 0), "博物馆"),
                new Suggestion(target, "不符合时段的调整", LocalTime.parse(newStart), LocalTime.parse(newEnd), "书店")));
        assertRejectedWithoutWrites(preview(locks, AFTERNOON), before);
    }

    @ParameterizedTest
    @ValueSource(strings = {"locked", "tomorrow"})
    void rejectsChangesToProtectedIdsEvenWhenTimesFit(String protectedId) throws Exception {
        long booked = addActivity(day, "已预约", "13:00", "13:30", 4);
        jdbc.update("UPDATE trip_activities SET start_time='13:00', end_time='13:30' WHERE id=?", tomorrow);
        var locks = Set.of(booked);
        var before = allActivities();
        long target = protectedId.equals("locked") ? booked : tomorrow;
        suggest(locks, AFTERNOON, List.of(
                new Suggestion(afternoon, "范围内的调整", LocalTime.of(14, 0), LocalTime.of(16, 0), "博物馆"),
                new Suggestion(target, "只改名称", null, null, null)));
        assertRejectedWithoutWrites(preview(locks, AFTERNOON), before);
    }

    private void assertRejectedWithoutWrites(JsonNode rejected, List<Map<String, Object>> before) {
        assertEquals(ResultCode.AI_GENERATION_FAILED.getCode(), rejected.required("code").asInt(), rejected.toString());
        assertTrue(rejected.path("data").path("previewId").isMissingNode());
        assertEquals(before, allActivities());
        assertEquals(0L, jdbc.queryForObject("SELECT COUNT(*) FROM day_optimization_previews WHERE trip_id = ?", Long.class, trip));
    }

    private List<Map<String, Object>> untouchedActivities(Set<Long> edited) {
        return allActivities().stream().filter(activity -> !edited.contains(activity.get("id"))).toList();
    }

    private void suggest(List<Suggestion> suggestions) {
        suggest(Set.of(dinner), null, suggestions);
    }

    private void suggest(Set<Long> locked, DayOptimizationTimeWindow window, List<Suggestion> suggestions) {
        when(planner.propose(eq("苏州"), any(), argThat(ids -> ids != null && ids.containsAll(locked)), eq(REQUEST), eq(window)))
                .thenReturn(suggestions);
    }

    private JsonNode preview() throws Exception {
        return preview(Set.of(dinner), null);
    }

    private JsonNode preview(Set<Long> locked, DayOptimizationTimeWindow window) throws Exception {
        var request = new HashMap<String, Object>();
        request.put("instruction", REQUEST);
        request.put("lockedActivityIds", locked);
        if (window != null) {
            request.put("timeWindow", Map.of("startTime", window.startTime().toString(), "endTime", window.endTime().toString()));
        }
        String body = json.writeValueAsString(request);
        return json.readTree(mvc.perform(post(route + "/preview")
                        .header("Authorization", authorization).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray());
    }

    private JsonNode confirm(String previewId) throws Exception {
        return json.readTree(mvc.perform(post(route + "/" + previewId + "/confirm").header("Authorization", authorization))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray());
    }

    private long addDay(int number, String date) {
        return jdbc.queryForObject("INSERT INTO trip_days (trip_id,day_number,date) VALUES (?,?,?::date) RETURNING id",
                Long.class, trip, number, date);
    }

    private long addActivity(long dayId, String name, String start, String end, int position) {
        return jdbc.queryForObject("""
                INSERT INTO trip_activities
                    (trip_day_id,name,description,start_time,end_time,category,place,notes,sort_order)
                VALUES (?,?, '原始详情',?::time,?::time,'sightseeing','原始地点','原始备注',?) RETURNING id
                """, Long.class, dayId, name, start, end, position);
    }

    private List<Map<String, Object>> allActivities() {
        return jdbc.queryForList("""
                SELECT a.* FROM trip_activities a JOIN trip_days d ON d.id = a.trip_day_id
                WHERE d.trip_id = ? ORDER BY a.id
                """, trip);
    }

    private Map<String, Object> row(long activityId) {
        return jdbc.queryForMap("SELECT * FROM trip_activities WHERE id = ?", activityId);
    }
}
