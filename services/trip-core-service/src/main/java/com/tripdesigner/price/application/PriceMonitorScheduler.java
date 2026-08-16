package com.tripdesigner.price.application;

import com.tripdesigner.common.observability.BusinessMetrics;
import com.tripdesigner.common.scheduling.DistributedJobLeaseService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.UUID;

/**
 * 价格监测定时任务。
 *
 * 每小时执行一次，扫描所有 ACTIVE 监测，刷新当前价格，
 * 并在达到目标价格时触发通知。需要 @EnableScheduling 支持
 * （由 PriceMonitorConfig 或主启动类启用）。
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class PriceMonitorScheduler {

    private final PriceMonitorAppService priceMonitorAppService;
    private final BusinessMetrics businessMetrics;
    private final DistributedJobLeaseService jobLeaseService;
    private final String ownerId = UUID.randomUUID().toString();

    private static final String JOB_NAME = "price-monitor-hourly";

    /**
     * 每小时执行一次价格检查与通知。
     * fixedRate = 3_600_000 ms = 1 小时。
     */
    @Scheduled(fixedRate = 3_600_000L)
    public void runHourlyCheck() {
        if (!jobLeaseService.tryAcquire(JOB_NAME, ownerId, 3_900)) {
            log.debug("[PriceMonitorScheduler] Another instance owns the hourly scan lease");
            return;
        }
        long startedAt = System.nanoTime();
        try {
            int triggered = priceMonitorAppService.checkAndNotifyPriceDrop();
            businessMetrics.recordPriceMonitorScan(
                    Duration.ofNanos(System.nanoTime() - startedAt), triggered);
            log.info("[PriceMonitorScheduler] Hourly check finished: triggered={}", triggered);
        } catch (Exception e) {
            businessMetrics.recordPriceMonitorScan(
                    Duration.ofNanos(System.nanoTime() - startedAt), 0);
            log.error("[PriceMonitorScheduler] Hourly check failed: {}", e.getMessage(), e);
        } finally {
            jobLeaseService.release(JOB_NAME, ownerId);
        }
    }
}
