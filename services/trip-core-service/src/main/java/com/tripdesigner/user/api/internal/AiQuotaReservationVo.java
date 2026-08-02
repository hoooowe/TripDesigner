package com.tripdesigner.user.api.internal;

public record AiQuotaReservationVo(
        String reservationId,
        Long userId,
        int remaining,
        boolean duplicate) {
}
