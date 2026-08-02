package com.tripdesigner.ai.trip;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * 单体兼容模式不执行远程额度扣减；cloud 模式切换为 Feign + Seata 实现。
 */
@Component
@ConditionalOnProperty(prefix = "trip.clients.identity", name = "remote",
        havingValue = "false", matchIfMissing = true)
public class LocalAiQuotaGateway implements AiQuotaGateway {

    @Override
    public QuotaReservation reserve(Long userId, String reservationId) {
        return new QuotaReservation(reservationId, -1, false);
    }
}
