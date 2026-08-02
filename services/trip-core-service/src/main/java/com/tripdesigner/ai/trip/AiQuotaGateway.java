package com.tripdesigner.ai.trip;

public interface AiQuotaGateway {

    QuotaReservation reserve(Long userId, String reservationId);

    record QuotaReservation(String reservationId, int remaining, boolean duplicate) {
    }
}
