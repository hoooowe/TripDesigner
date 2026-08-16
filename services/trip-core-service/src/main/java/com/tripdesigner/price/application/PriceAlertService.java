package com.tripdesigner.price.application;

import com.tripdesigner.common.exception.BizException;
import com.tripdesigner.common.response.ResultCode;
import com.tripdesigner.common.security.UserContext;
import com.tripdesigner.common.security.UserContextHolder;
import com.tripdesigner.price.api.vo.PriceAlertVo;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
public class PriceAlertService {

    private final JdbcTemplate jdbcTemplate;

    @Transactional(readOnly = true)
    public List<PriceAlertVo> listMine() {
        UserContext context = UserContextHolder.get();
        if (context == null) {
            throw new BizException(ResultCode.AUTH_TOKEN_INVALID, "authentication required");
        }
        return jdbcTemplate.query("""
                SELECT id, monitor_id, departure, destination, monitor_type,
                       current_price, target_price, created_at, read_at
                FROM price_alerts
                WHERE user_id = ?
                ORDER BY created_at DESC
                LIMIT 100
                """, (rs, rowNum) -> new PriceAlertVo(
                rs.getLong("id"), rs.getLong("monitor_id"), rs.getString("departure"),
                rs.getString("destination"), rs.getString("monitor_type"),
                rs.getBigDecimal("current_price"), rs.getBigDecimal("target_price"),
                rs.getTimestamp("created_at").toInstant(),
                rs.getTimestamp("read_at") == null ? null : rs.getTimestamp("read_at").toInstant()),
                context.userId());
    }
}
