package com.tripdesigner.trip.api.vo;

import com.tripdesigner.trip.api.dto.DayOptimizationTimeWindow;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

public record DayOptimizationPreview(UUID previewId, Long dayId, List<Change> changes,
                                     DayOptimizationTimeWindow timeWindow) {
    public record Change(Long activityId, String name, Slot before, Slot after) {}

    public record Slot(String name, LocalTime startTime, LocalTime endTime, String place) {
        public static Slot from(TripActivityVo activity) {
            return new Slot(activity.getName(), activity.getStartTime(), activity.getEndTime(), activity.getPlace());
        }
    }
}
