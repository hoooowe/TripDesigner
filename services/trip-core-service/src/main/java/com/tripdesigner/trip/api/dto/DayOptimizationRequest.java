package com.tripdesigner.trip.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.util.Set;

public record DayOptimizationRequest(
        @NotBlank @Size(max = 1000) String instruction,
        Set<@NotNull @Positive Long> lockedActivityIds,
        DayOptimizationTimeWindow timeWindow) {
    public DayOptimizationRequest {
        if (lockedActivityIds == null) lockedActivityIds = Set.of();
    }
}
