package com.tripdesigner.price.application;

import com.tripdesigner.common.exception.BizException;
import com.tripdesigner.common.security.UserContext;
import com.tripdesigner.common.security.UserContextHolder;
import com.tripdesigner.price.api.dto.CreateMonitorRequest;
import com.tripdesigner.price.api.vo.PriceMonitorVo;
import com.tripdesigner.price.domain.PriceMonitorRepository;
import com.tripdesigner.price.domain.PriceMonitor;
import com.tripdesigner.price.domain.MonitorStatus;
import com.tripdesigner.price.domain.MonitorType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PriceMonitorAppServiceTest {

    @Mock
    private PriceMonitorRepository repository;

    @Mock
    private PriceMonitorService priceMonitorService;

    @Mock
    private PriceMonitorScanPersistenceService scanPersistenceService;

    private PriceMonitorAppService service;

    @BeforeEach
    void setUp() {
        service = new PriceMonitorAppService(repository, priceMonitorService, scanPersistenceService);
        UserContextHolder.set(new UserContext(7L, "user@example.com"));
    }

    @AfterEach
    void tearDown() {
        UserContextHolder.clear();
    }

    @Test
    void createMonitor_tracksWholeRouteWindow_withoutFixedTrainTime() {
        LocalDate start = LocalDate.now().plusDays(2);
        LocalDate end = start.plusDays(20);
        CreateMonitorRequest request = request("TRAIN", "北京", "上海", start, end);
        when(repository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        PriceMonitorVo result = service.createMonitor(request);

        assertEquals("TRAIN", result.getMonitorType());
        assertEquals("北京", result.getDeparture());
        assertEquals("上海", result.getDestination());
        assertEquals(start, result.getTravelStartDate());
        assertEquals(end, result.getTravelEndDate());
        assertNull(result.getTicketClass());
    }

    @Test
    void createMonitor_requiresDeparture_forRouteMonitoring() {
        CreateMonitorRequest request = request(
                "FLIGHT", null, "上海", LocalDate.now(), LocalDate.now().plusDays(10));

        assertThrows(BizException.class, () -> service.createMonitor(request));

        verify(repository, never()).save(any());
    }

    @Test
    void createMonitor_rejectsWindowLongerThanNinetyDays() {
        LocalDate start = LocalDate.now();
        CreateMonitorRequest request = request("TRAIN", "北京", "上海", start, start.plusDays(91));

        assertThrows(BizException.class, () -> service.createMonitor(request));

        verify(repository, never()).save(any());
    }

    @Test
    void priceCheck_scansActiveMonitorsInCursorBatches() {
        ReflectionTestUtils.setField(service, "monitorBatchSize", 1);
        PriceMonitor first = activeMonitor(1L, "上海", new BigDecimal("100"));
        PriceMonitor second = activeMonitor(2L, "广州", new BigDecimal("80"));
        when(repository.findActiveBatchAfterId(0L, 1)).thenReturn(List.of(first));
        when(repository.findActiveBatchAfterId(1L, 1)).thenReturn(List.of(second));
        when(repository.findActiveBatchAfterId(2L, 1)).thenReturn(List.of());
        when(priceMonitorService.fetchLowestPrice(any(), any(), any(), any(), any(), any()))
                .thenReturn(new BigDecimal("90"), new BigDecimal("120"));
        int triggered = service.checkAndNotifyPriceDrop();

        assertEquals(1, triggered);
        verify(repository).findActiveBatchAfterId(2L, 1);
    }

    private CreateMonitorRequest request(
            String type, String departure, String destination, LocalDate start, LocalDate end) {
        CreateMonitorRequest request = new CreateMonitorRequest();
        request.setMonitorType(type);
        request.setDeparture(departure);
        request.setDestination(destination);
        request.setTravelStartDate(start);
        request.setTravelEndDate(end);
        return request;
    }

    private PriceMonitor activeMonitor(Long id, String destination, BigDecimal targetPrice) {
        return PriceMonitor.builder()
                .id(id)
                .userId(7L)
                .departure("北京")
                .destination(destination)
                .travelStartDate(LocalDate.now())
                .travelEndDate(LocalDate.now().plusDays(10))
                .monitorType(MonitorType.TRAIN)
                .targetPrice(targetPrice)
                .priceHistory(List.of())
                .status(MonitorStatus.ACTIVE)
                .version(0)
                .build();
    }
}
