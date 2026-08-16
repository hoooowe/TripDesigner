package com.tripdesigner.price.api.vo;

import java.math.BigDecimal;
import java.time.Instant;

public record PriceAlertVo(
        Long id,
        Long monitorId,
        String departure,
        String destination,
        String monitorType,
        BigDecimal currentPrice,
        BigDecimal targetPrice,
        Instant createdAt,
        Instant readAt) {
}
