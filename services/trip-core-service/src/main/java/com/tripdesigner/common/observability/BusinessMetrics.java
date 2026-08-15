package com.tripdesigner.common.observability;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.DistributionSummary;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * 业务指标统一入口。指标标签只使用有限枚举值，避免用户 ID、会话 ID等高基数标签。
 */
@Component
public class BusinessMetrics {

    private final MeterRegistry registry;
    private final Timer workflowQueueWait;
    private final Counter workflowDuplicates;
    private final Timer priceMonitorScan;
    private final DistributionSummary priceMonitorTriggered;

    public BusinessMetrics(MeterRegistry registry) {
        this.registry = registry;
        this.workflowQueueWait = Timer.builder("trip.workflow.queue.wait")
                .description("AI workflow time spent waiting in RabbitMQ")
                .publishPercentileHistogram()
                .register(registry);
        this.workflowDuplicates = Counter.builder("trip.workflow.messages.duplicate")
                .description("Workflow messages rejected by Inbox idempotency")
                .register(registry);
        this.priceMonitorScan = Timer.builder("trip.price.monitor.scan")
                .description("Duration of one price-monitor scheduler scan")
                .publishPercentileHistogram()
                .register(registry);
        this.priceMonitorTriggered = DistributionSummary.builder("trip.price.monitor.triggered")
                .description("Price alerts triggered by one scheduler scan")
                .register(registry);
    }

    public void recordWorkflowQueueWait(long waitMillis) {
        workflowQueueWait.record(Duration.ofMillis(Math.max(0, waitMillis)));
    }

    public void incrementWorkflowDuplicate() {
        workflowDuplicates.increment();
    }

    public void recordWorkflowExecution(Duration duration, String outcome) {
        Timer.builder("trip.workflow.execution")
                .description("End-to-end multi-agent workflow execution time")
                .tag("outcome", normalizeOutcome(outcome))
                .publishPercentileHistogram()
                .register(registry)
                .record(duration);
    }

    public void recordPriceMonitorScan(Duration duration, int triggered) {
        priceMonitorScan.record(duration);
        priceMonitorTriggered.record(Math.max(0, triggered));
    }

    private String normalizeOutcome(String outcome) {
        return "completed".equalsIgnoreCase(outcome) ? "completed" : "failed";
    }
}
