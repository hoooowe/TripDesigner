package com.tripdesigner.price.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 后台调度配置。
 *
 * 默认启用所有 {@code @Scheduled} 任务；测试或只读实例可以通过
 * {@code trip.scheduling.enabled=false} 关闭后台调度，避免多个实例重复扫描。
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(prefix = "trip.scheduling", name = "enabled", havingValue = "true", matchIfMissing = true)
public class PriceMonitorConfig {
}
