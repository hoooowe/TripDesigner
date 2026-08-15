package com.tripdesigner.price.application;

import com.tripdesigner.common.exception.BizException;
import com.tripdesigner.common.response.ResultCode;
import com.tripdesigner.price.domain.MonitorType;
import com.tripdesigner.price.domain.PriceQuote;
import com.tripdesigner.price.domain.PriceQuoteProvider;
import com.tripdesigner.price.domain.PriceQuoteQuery;
import com.tripdesigner.price.domain.TicketClass;
import com.tripdesigner.price.domain.TrainTicketInfo;
import com.tripdesigner.price.domain.TrainTicketRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Service
@RequiredArgsConstructor
@Slf4j
public class PriceMonitorService {

    private final StringRedisTemplate redisTemplate;
    private final TrainTicketRepository trainTicketRepository;
    private final List<PriceQuoteProvider> priceQuoteProviders;

    private static final String PRICE_CACHE_KEY_PREFIX = "price:";
    private static final Duration CACHE_TTL = Duration.ofHours(1);

    /**
     * 返回路线在给定出行日期范围内所有候选车次/航班的最低价格。
     * ticketClass 为空时不限制席别或舱位。
     */
    public BigDecimal fetchLowestPrice(
            String departure,
            String destination,
            MonitorType type,
            TicketClass ticketClass,
            LocalDate travelStartDate,
            LocalDate travelEndDate) {
        String cacheKey = buildCacheKey(
                departure, destination, type, ticketClass, travelStartDate, travelEndDate);
        try {
            String cached = redisTemplate.opsForValue().get(cacheKey);
            if (cached != null) {
                return new BigDecimal(cached);
            }
        } catch (Exception e) {
            log.warn("[PriceMonitorService] Cache read failed for {}: {}", cacheKey, e.getMessage());
        }

        BigDecimal price = queryProviders(new PriceQuoteQuery(
                departure, destination, type, ticketClass, travelStartDate, travelEndDate));
        try {
            redisTemplate.opsForValue().set(cacheKey, price.toPlainString(), CACHE_TTL);
        } catch (Exception e) {
            log.warn("[PriceMonitorService] Cache write failed for {}: {}", cacheKey, e.getMessage());
        }
        return price;
    }

    public BigDecimal fetchCurrentPrice(String departure, String destination, MonitorType type, TicketClass ticketClass) {
        return fetchLowestPrice(departure, destination, type, ticketClass, null, null);
    }

    public BigDecimal fetchCurrentPrice(String departure, String destination, MonitorType type) {
        return fetchCurrentPrice(departure, destination, type, null);
    }

    public BigDecimal fetchCurrentPrice(String destination, MonitorType type) {
        return fetchCurrentPrice(null, destination, type);
    }

    public List<TrainTicketInfo> findTrainTickets(String departure, String destination) {
        return trainTicketRepository.findByRoute(departure, destination);
    }

    public List<TrainTicketInfo> findTrainTickets(String departure, String destination, TicketClass ticketClass) {
        if (ticketClass != null) {
            return trainTicketRepository.findByRouteAndClass(departure, destination, ticketClass);
        }
        return trainTicketRepository.findByRoute(departure, destination);
    }

    private BigDecimal queryProviders(PriceQuoteQuery query) {
        List<PriceQuote> primaryQuotes = new ArrayList<>();
        List<PriceQuote> fallbackQuotes = new ArrayList<>();
        for (PriceQuoteProvider provider : priceQuoteProviders) {
            if (!provider.supports(query.monitorType())) continue;
            try {
                provider.findLowestPrice(query).ifPresent(quote -> {
                    if (provider.fallbackOnly()) fallbackQuotes.add(quote);
                    else primaryQuotes.add(quote);
                });
            } catch (Exception e) {
                log.warn("[PriceMonitorService] Provider {} failed for {}->{}: {}",
                        provider.getClass().getSimpleName(), query.departure(), query.destination(), e.getMessage());
            }
        }
        List<PriceQuote> available = primaryQuotes.isEmpty() ? fallbackQuotes : primaryQuotes;
        PriceQuote lowest = available.stream()
                .min((left, right) -> left.price().compareTo(right.price()))
                .orElseThrow(() -> new BizException(ResultCode.SERVICE_UNAVAILABLE,
                        "no price provider returned an available quote"));
        log.debug("[PriceMonitorService] Lowest quote source={} candidates={} price={}",
                lowest.source(), lowest.candidateCount(), lowest.price());
        return lowest.price();
    }

    private String buildCacheKey(
            String departure,
            String destination,
            MonitorType type,
            TicketClass ticketClass,
            LocalDate travelStartDate,
            LocalDate travelEndDate) {
        String safeDep = departure == null ? "" : departure.trim().toLowerCase();
        String safeDest = destination == null ? "unknown" : destination.trim().toLowerCase();
        String route = safeDep.isEmpty() ? safeDest : (safeDep + "-" + safeDest);
        String classPart = ticketClass != null ? ":" + ticketClass.name() : "";
        String windowPart = ":" + (travelStartDate != null ? travelStartDate : "any")
                + ":" + (travelEndDate != null ? travelEndDate : "any");
        return PRICE_CACHE_KEY_PREFIX + route + ":" + (type != null ? type.name() : "UNKNOWN")
                + classPart + windowPart;
    }
}
