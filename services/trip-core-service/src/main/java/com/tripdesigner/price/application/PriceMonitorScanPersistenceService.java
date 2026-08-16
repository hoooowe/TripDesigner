package com.tripdesigner.price.application;

import com.tripdesigner.price.domain.PriceMonitor;
import com.tripdesigner.price.domain.PriceMonitorRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 单条价格扫描结果的短事务：更新监测并持久化站内提醒。 */
@Service
@RequiredArgsConstructor
public class PriceMonitorScanPersistenceService {

    private final PriceMonitorRepository repository;
    private final JdbcTemplate jdbcTemplate;

    @Transactional
    public void persist(PriceMonitor monitor, boolean createAlert) {
        repository.save(monitor);
        if (!createAlert) {
            return;
        }
        jdbcTemplate.update("""
                INSERT INTO price_alerts
                    (monitor_id, user_id, departure, destination, monitor_type, current_price, target_price)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (monitor_id) DO NOTHING
                """, monitor.getId(), monitor.getUserId(), monitor.getDeparture(), monitor.getDestination(),
                monitor.getMonitorType().name(), monitor.getCurrentPrice(), monitor.getTargetPrice());
    }
}
