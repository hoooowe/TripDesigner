package com.tripdesigner.trip.api.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.OptBoolean;

import java.time.LocalTime;

public record DayOptimizationTimeWindow(
        @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "HH:mm", lenient = OptBoolean.FALSE) LocalTime startTime,
        @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "HH:mm", lenient = OptBoolean.FALSE) LocalTime endTime) {

    public boolean valid() {
        return wholeMinute(startTime) && wholeMinute(endTime) && startTime.isBefore(endTime);
    }

    private static boolean wholeMinute(LocalTime value) {
        return value != null && value.getSecond() == 0 && value.getNano() == 0;
    }

    public boolean contains(LocalTime start, LocalTime end) {
        return start != null && end != null && start.isBefore(end)
                && !start.isBefore(startTime) && !end.isAfter(endTime);
    }
}
