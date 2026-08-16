package com.tripdesigner.ai.trip;

import com.tripdesigner.user.api.internal.AiQuotaReservationVo;
import com.tripdesigner.user.application.AiQuotaAppService;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * 单体兼容模式直接调用本地额度应用服务；cloud 模式切换为 Feign + Seata。
 * 两种部署形态保持完全相同的额度、幂等和耗尽语义，避免本地演示绕过业务规则。
 */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "trip.clients.identity", name = "remote",
        havingValue = "false", matchIfMissing = true)
public class LocalAiQuotaGateway implements AiQuotaGateway {

    private final AiQuotaAppService quotaAppService;

    @Override
    public QuotaReservation reserve(Long userId, String reservationId) {
        AiQuotaReservationVo reservation = quotaAppService.reserve(userId, reservationId);
        return new QuotaReservation(
                reservation.reservationId(),
                reservation.remaining(),
                reservation.duplicate());
    }
}
