package com.tripdesigner.price.application;

import com.tripdesigner.price.domain.MonitorType;
import com.tripdesigner.price.domain.PriceQuote;
import com.tripdesigner.price.domain.PriceQuoteProvider;
import com.tripdesigner.price.domain.TrainTicketInfo;
import com.tripdesigner.price.domain.TrainTicketRepository;
import com.tripdesigner.price.infrastructure.provider.TrainPriceQuoteProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.mock;

@ExtendWith(MockitoExtension.class)
class PriceMonitorServiceTest {

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    @Mock
    private TrainTicketRepository trainTicketRepository;

    private PriceMonitorService service;

    @BeforeEach
    void setUp() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(anyString())).thenReturn(null);
        service = new PriceMonitorService(
                redisTemplate,
                trainTicketRepository,
                List.of(new TrainPriceQuoteProvider(trainTicketRepository)));
    }

    @Test
    void fetchLowestPrice_considersEveryTrainOnTheRoute() {
        LocalDate startDate = LocalDate.now().plusDays(1);
        LocalDate endDate = LocalDate.now().plusDays(30);
        when(trainTicketRepository.findByRouteAndDateRange(
                "北京", "上海", null, startDate, endDate)).thenReturn(List.of(
                ticket("G1", "500"),
                ticket("D5", "100"),
                ticket("K9", "250")));

        BigDecimal result = service.fetchLowestPrice(
                "北京",
                "上海",
                MonitorType.TRAIN,
                null,
                startDate,
                endDate);

        assertEquals(new BigDecimal("100"), result);
    }

    @Test
    void fetchLowestPrice_prefersRealProviderOverSimulationFallback() {
        PriceQuoteProvider realProvider = mock(PriceQuoteProvider.class);
        PriceQuoteProvider fallbackProvider = mock(PriceQuoteProvider.class);
        when(realProvider.supports(MonitorType.FLIGHT)).thenReturn(true);
        when(fallbackProvider.supports(MonitorType.FLIGHT)).thenReturn(true);
        when(fallbackProvider.fallbackOnly()).thenReturn(true);
        when(realProvider.findLowestPrice(org.mockito.ArgumentMatchers.any()))
                .thenReturn(Optional.of(new PriceQuote(
                        new BigDecimal("680"), "real-flight-api", 12, Instant.now())));
        when(fallbackProvider.findLowestPrice(org.mockito.ArgumentMatchers.any()))
                .thenReturn(Optional.of(new PriceQuote(
                        new BigDecimal("500"), "local-simulation", 30, Instant.now())));
        service = new PriceMonitorService(
                redisTemplate, trainTicketRepository, List.of(realProvider, fallbackProvider));

        BigDecimal result = service.fetchLowestPrice(
                "北京", "上海", MonitorType.FLIGHT, null,
                LocalDate.now().plusDays(1), LocalDate.now().plusDays(30));

        assertEquals(new BigDecimal("680"), result);
    }

    private TrainTicketInfo ticket(String number, String price) {
        return TrainTicketInfo.create(
                "北京",
                "上海",
                number,
                null,
                new BigDecimal(price),
                LocalTime.of(8, 0),
                LocalTime.of(13, 0),
                300,
                "CRH");
    }
}
