package com.tripdesigner.ai.trip;

import com.tripdesigner.user.api.internal.AiQuotaReservationVo;
import com.tripdesigner.user.application.AiQuotaAppService;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class LocalAiQuotaGatewayTest {

    @Test
    void reserve_usesSameBusinessSemanticsAsRemoteGateway() {
        AiQuotaAppService appService = mock(AiQuotaAppService.class);
        when(appService.reserve(3L, "request-1"))
                .thenReturn(new AiQuotaReservationVo("request-1", 3L, 7, true));
        LocalAiQuotaGateway gateway = new LocalAiQuotaGateway(appService);

        AiQuotaGateway.QuotaReservation result = gateway.reserve(3L, "request-1");

        assertEquals(7, result.remaining());
        assertTrue(result.duplicate());
        verify(appService).reserve(3L, "request-1");
    }
}
