package com.tripdesigner.user.application;

import com.tripdesigner.common.exception.BizException;
import com.tripdesigner.common.response.ResultCode;
import com.tripdesigner.user.api.internal.AiQuotaReservationVo;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AiQuotaAppService {

    private final JdbcTemplate jdbcTemplate;

    @Value("${trip.ai.quota.initial:20}")
    private int initialQuota;

    /**
     * 幂等预留一次 AI 生成额度。
     *
     * Seata XID 会由 OpenFeign 自动传播到当前服务，本地事务因此成为全局事务分支。
     */
    @Transactional
    public AiQuotaReservationVo reserve(Long userId, String reservationId) {
        int inserted = jdbcTemplate.update("""
                INSERT INTO ai_quota_reservations (reservation_id, user_id, status)
                VALUES (?, ?, 'RESERVED')
                ON CONFLICT (reservation_id) DO NOTHING
                """, reservationId, userId);

        if (inserted == 0) {
            Long ownerId = jdbcTemplate.queryForObject(
                    "SELECT user_id FROM ai_quota_reservations WHERE reservation_id = ?",
                    Long.class,
                    reservationId);
            if (!userId.equals(ownerId)) {
                throw new BizException(ResultCode.COMMON_BAD_REQUEST,
                        "idempotency key already belongs to another user");
            }
            return new AiQuotaReservationVo(
                    reservationId, userId, remaining(userId), true);
        }

        jdbcTemplate.update("""
                INSERT INTO user_ai_quotas (user_id, remaining)
                VALUES (?, ?)
                ON CONFLICT (user_id) DO NOTHING
                """, userId, initialQuota);

        int updated = jdbcTemplate.update("""
                UPDATE user_ai_quotas
                SET remaining = remaining - 1,
                    version = version + 1,
                    updated_at = CURRENT_TIMESTAMP
                WHERE user_id = ? AND remaining > 0
                """, userId);
        if (updated == 0) {
            throw new BizException(ResultCode.AI_QUOTA_EXHAUSTED);
        }

        return new AiQuotaReservationVo(
                reservationId, userId, remaining(userId), false);
    }

    private int remaining(Long userId) {
        Integer remaining = jdbcTemplate.queryForObject(
                "SELECT remaining FROM user_ai_quotas WHERE user_id = ?",
                Integer.class,
                userId);
        return remaining == null ? 0 : remaining;
    }
}
