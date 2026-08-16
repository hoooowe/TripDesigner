package com.tripdesigner.price.application;

import com.tripdesigner.common.exception.BizException;
import com.tripdesigner.common.response.ResultCode;
import com.tripdesigner.common.security.UserContext;
import com.tripdesigner.common.security.UserContextHolder;
import com.tripdesigner.price.api.dto.CreateMonitorRequest;
import com.tripdesigner.price.api.vo.PriceMonitorVo;
import com.tripdesigner.price.domain.MonitorStatus;
import com.tripdesigner.price.domain.MonitorType;
import com.tripdesigner.price.domain.PriceMonitor;
import com.tripdesigner.price.domain.PriceMonitorRepository;
import com.tripdesigner.price.domain.TicketClass;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * 价格监测应用服务。
 *
 * 编排价格监测的创建、查询、取消、删除等业务用例，
 * 并提供定时任务调用的 checkAndNotifyPriceDrop() 方法。
 *
 * 所有面向用户的操作均要求认证且只能操作当前用户的数据。
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class PriceMonitorAppService {

    private final PriceMonitorRepository repository;
    private final PriceMonitorService priceService;
    private final PriceMonitorScanPersistenceService scanPersistenceService;

    private static final String PRICE_SOURCE = "route-window-lowest";
    private static final int DEFAULT_WINDOW_DAYS = 30;
    private static final int MAX_WINDOW_DAYS = 90;

    @Value("${trip.price.monitor-batch-size:200}")
    private int monitorBatchSize = 200;

    @Transactional
    public PriceMonitorVo createMonitor(CreateMonitorRequest req) {
        UserContext ctx = requireAuth();
        MonitorType type = parseMonitorType(req.getMonitorType());
        TicketClass ticketClass = parseTicketClass(req.getTicketClass());
        String departure = trimToNull(req.getDeparture());
        String destination = req.getDestination().trim();
        if (type != MonitorType.HOTEL && departure == null) {
            throw new BizException(ResultCode.COMMON_BAD_REQUEST,
                    "departure is required for flight or train monitoring");
        }
        LocalDate travelStartDate = req.getTravelStartDate() != null
                ? req.getTravelStartDate()
                : LocalDate.now();
        LocalDate travelEndDate = req.getTravelEndDate() != null
                ? req.getTravelEndDate()
                : travelStartDate.plusDays(DEFAULT_WINDOW_DAYS);
        validateTravelWindow(travelStartDate, travelEndDate);

        PriceMonitor monitor = PriceMonitor.create(
                ctx.userId(),
                req.getTripId(),
                destination,
                departure,
                type,
                ticketClass,
                travelStartDate,
                travelEndDate,
                req.getTargetPrice()
        );
        PriceMonitor saved = repository.save(monitor);
        return PriceMonitorVo.from(saved);
    }

    @Transactional(readOnly = true)
    public List<PriceMonitorVo> listMyMonitors() {
        UserContext ctx = requireAuth();
        return repository.findByUserId(ctx.userId()).stream()
                .map(PriceMonitorVo::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public PriceMonitorVo getMonitor(Long id) {
        UserContext ctx = requireAuth();
        PriceMonitor monitor = loadOwned(id, ctx.userId());
        return PriceMonitorVo.from(monitor);
    }

    @Transactional
    public PriceMonitorVo cancelMonitor(Long id) {
        UserContext ctx = requireAuth();
        PriceMonitor monitor = loadOwned(id, ctx.userId());
        PriceMonitor cancelled = monitor.withStatus(MonitorStatus.CANCELLED);
        PriceMonitor saved = repository.save(cancelled);
        return PriceMonitorVo.from(saved);
    }

    @Transactional
    public void deleteMonitor(Long id) {
        UserContext ctx = requireAuth();
        loadOwned(id, ctx.userId());
        repository.deleteById(id);
    }

    /**
     * 检查所有 ACTIVE 监测的价格变化，并在达到目标价格时触发通知。
     * 由定时任务 PriceMonitorScheduler 每小时调用一次。
     *
     * @return 本次触发的监测数量
     */
    public int checkAndNotifyPriceDrop() {
        int triggered = 0;
        long cursor = 0L;
        int batchSize = Math.max(1, Math.min(monitorBatchSize, 1000));
        while (true) {
            List<PriceMonitor> batch = repository.findActiveBatchAfterId(cursor, batchSize);
            if (batch.isEmpty()) break;
            for (PriceMonitor monitor : batch) {
                cursor = Math.max(cursor, monitor.getId());
                try {
                    if (monitor.getTravelEndDate() != null
                            && monitor.getTravelEndDate().isBefore(LocalDate.now())) {
                        scanPersistenceService.persist(monitor.withStatus(MonitorStatus.EXPIRED), false);
                        continue;
                    }
                    BigDecimal currentPrice = priceService.fetchLowestPrice(
                            monitor.getDeparture(), monitor.getDestination(),
                            monitor.getMonitorType(), monitor.getTicketClass(),
                            monitor.getTravelStartDate(), monitor.getTravelEndDate());
                    PriceMonitor updated = monitor.withUpdatedPrice(currentPrice, PRICE_SOURCE);
                    boolean shouldNotify = updated.shouldNotify();
                    if (shouldNotify) {
                        updated = markNotified(updated);
                        triggered++;
                        log.info("[PriceMonitor] Triggered: monitorId={} destination={} currentPrice={} targetPrice={}",
                                updated.getId(), updated.getDestination(),
                                updated.getCurrentPrice(), updated.getTargetPrice());
                    }
                    // 网络价格查询已结束；每个监测仅在这个短事务中更新并创建提醒。
                    scanPersistenceService.persist(updated, shouldNotify);
                } catch (Exception e) {
                    log.warn("[PriceMonitor] Check failed for monitorId={}: {}",
                            monitor.getId(), e.getMessage());
                }
            }
            if (batch.size() < batchSize) break;
        }
        if (triggered > 0) {
            log.info("[PriceMonitor] Durable in-app price alerts created: count={}", triggered);
        }
        return triggered;
    }

    /**
     * 标记为已通知并切换到 TRIGGERED 状态。
     * 通过 withStatus 切换状态，并将 notificationSent 置 true；
     * 因 PriceMonitor 不可变，这里重建一个带新标志的实例。
     */
    private PriceMonitor markNotified(PriceMonitor monitor) {
        PriceMonitor triggered = monitor.withStatus(MonitorStatus.TRIGGERED);
        return PriceMonitor.builder()
                .id(triggered.getId())
                .userId(triggered.getUserId())
                .tripId(triggered.getTripId())
                .destination(triggered.getDestination())
                .departure(triggered.getDeparture())
                .ticketClass(triggered.getTicketClass())
                .travelStartDate(triggered.getTravelStartDate())
                .travelEndDate(triggered.getTravelEndDate())
                .monitorType(triggered.getMonitorType())
                .targetPrice(triggered.getTargetPrice())
                .currentPrice(triggered.getCurrentPrice())
                .lowestPrice(triggered.getLowestPrice())
                .priceHistory(triggered.getPriceHistory())
                .notificationSent(true)
                .status(triggered.getStatus())
                .createdAt(triggered.getCreatedAt())
                .updatedAt(triggered.getUpdatedAt())
                .version(triggered.getVersion())
                .build();
    }

    private PriceMonitor loadOwned(Long id, Long currentUserId) {
        PriceMonitor monitor = repository.findById(id)
                .orElseThrow(() -> new BizException(ResultCode.COMMON_NOT_FOUND, "price monitor not found"));
        if (!monitor.getUserId().equals(currentUserId)) {
            throw new BizException(ResultCode.PERMISSION_DENIED, "price monitor does not belong to user");
        }
        return monitor;
    }

    private MonitorType parseMonitorType(String value) {
        if (value == null || value.isBlank()) return MonitorType.FLIGHT;
        try {
            return MonitorType.valueOf(value.toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new BizException(ResultCode.COMMON_BAD_REQUEST, "invalid monitorType: " + value);
        }
    }

    private TicketClass parseTicketClass(String value) {
        if (value == null || value.isBlank()) return null;
        try {
            return TicketClass.valueOf(value.toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new BizException(ResultCode.COMMON_BAD_REQUEST, "invalid ticketClass: " + value);
        }
    }

    private void validateTravelWindow(LocalDate startDate, LocalDate endDate) {
        if (startDate.isBefore(LocalDate.now())) {
            throw new BizException(ResultCode.COMMON_BAD_REQUEST,
                    "travelStartDate cannot be in the past");
        }
        if (endDate.isBefore(startDate)) {
            throw new BizException(ResultCode.COMMON_BAD_REQUEST,
                    "travelEndDate cannot be before travelStartDate");
        }
        if (ChronoUnit.DAYS.between(startDate, endDate) > MAX_WINDOW_DAYS) {
            throw new BizException(ResultCode.COMMON_BAD_REQUEST,
                    "travel date range cannot exceed " + MAX_WINDOW_DAYS + " days");
        }
    }

    private String trimToNull(String value) {
        if (value == null || value.isBlank()) return null;
        return value.trim();
    }

    private UserContext requireAuth() {
        UserContext ctx = UserContextHolder.get();
        if (ctx == null) {
            throw new BizException(ResultCode.AUTH_TOKEN_INVALID, "authentication required");
        }
        return ctx;
    }
}
