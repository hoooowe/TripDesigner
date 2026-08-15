package com.tripdesigner.price.infrastructure.provider;

import com.tripdesigner.price.domain.MonitorType;
import com.tripdesigner.price.domain.PriceQuote;
import com.tripdesigner.price.domain.PriceQuoteProvider;
import com.tripdesigner.price.domain.PriceQuoteQuery;
import com.tripdesigner.price.domain.TicketClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;

/** 本地演示报价源。生产环境通过 trip.price.simulation-enabled=false 禁用。 */
@Component
@Order(1000)
@ConditionalOnProperty(prefix = "trip.price", name = "simulation-enabled",
        havingValue = "true", matchIfMissing = true)
public class SimulatedPriceQuoteProvider implements PriceQuoteProvider {

    private static final double FLUCTUATION_RATIO = 0.2;

    @Override
    public boolean supports(MonitorType monitorType) {
        return monitorType != null;
    }

    @Override
    public Optional<PriceQuote> findLowestPrice(PriceQuoteQuery query) {
        BigDecimal base = switch (query.monitorType()) {
            case FLIGHT -> new BigDecimal("1200.00");
            case HOTEL -> new BigDecimal("500.00");
            case TRAIN -> new BigDecimal("300.00");
        };
        base = base.multiply(classMultiplier(query.ticketClass()));
        int routeLength = length(query.departure()) + length(query.destination());
        BigDecimal routeBase = base.add(BigDecimal.valueOf(routeLength * 5L));
        long days = query.travelStartDate() != null && query.travelEndDate() != null
                ? ChronoUnit.DAYS.between(query.travelStartDate(), query.travelEndDate()) + 1
                : 1;
        int samples = (int) Math.max(1, Math.min(days, 90));
        BigDecimal lowest = null;
        for (int i = 0; i < samples; i++) {
            BigDecimal candidate = fluctuate(routeBase);
            if (lowest == null || candidate.compareTo(lowest) < 0) {
                lowest = candidate;
            }
        }
        return Optional.of(new PriceQuote(lowest, "local-simulation", samples, Instant.now()));
    }

    @Override
    public boolean fallbackOnly() {
        return true;
    }

    private BigDecimal fluctuate(BigDecimal base) {
        double ratio = ThreadLocalRandom.current().nextDouble(-FLUCTUATION_RATIO, FLUCTUATION_RATIO);
        return base.add(base.multiply(BigDecimal.valueOf(ratio)))
                .max(BigDecimal.ONE)
                .setScale(2, RoundingMode.HALF_UP);
    }

    private BigDecimal classMultiplier(TicketClass ticketClass) {
        if (ticketClass == null) return BigDecimal.ONE;
        return switch (ticketClass) {
            case STANDING -> new BigDecimal("0.7");
            case HARD_SEAT -> new BigDecimal("0.8");
            case HARD_BERTH, SECOND_CLASS, ECONOMY -> BigDecimal.ONE;
            case SOFT_BERTH -> new BigDecimal("1.5");
            case FIRST_CLASS -> new BigDecimal("1.6");
            case BUSINESS -> new BigDecimal("2.5");
            case BUSINESS_CLASS -> new BigDecimal("3.0");
            case FIRST -> new BigDecimal("4.0");
        };
    }

    private int length(String value) {
        return value == null ? 0 : value.length();
    }
}
