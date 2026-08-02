package com.tripdesigner.integration.identity;

import com.tripdesigner.ai.trip.AiQuotaGateway;
import com.tripdesigner.common.exception.BizException;
import com.tripdesigner.common.response.Result;
import com.tripdesigner.common.response.ResultCode;
import com.tripdesigner.user.api.internal.AiQuotaReservationVo;
import com.tripdesigner.user.api.internal.ReserveAiQuotaRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(prefix = "trip.clients.identity", name = "remote", havingValue = "true")
public class FeignAiQuotaGateway implements AiQuotaGateway {

    private final IdentityQuotaClient identityQuotaClient;
    private final String internalToken;

    public FeignAiQuotaGateway(
            IdentityQuotaClient identityQuotaClient,
            @Value("${trip.internal.token}") String internalToken) {
        this.identityQuotaClient = identityQuotaClient;
        this.internalToken = internalToken;
    }

    @Override
    public QuotaReservation reserve(Long userId, String reservationId) {
        Result<AiQuotaReservationVo> result = identityQuotaClient.reserve(
                userId,
                new ReserveAiQuotaRequest(reservationId),
                internalToken);
        if (result.getCode() != ResultCode.SUCCESS.getCode() || result.getData() == null) {
            throw new BizException(ResultCode.SERVICE_UNAVAILABLE,
                    "identity service rejected AI quota reservation");
        }
        AiQuotaReservationVo reservation = result.getData();
        return new QuotaReservation(
                reservation.reservationId(),
                reservation.remaining(),
                reservation.duplicate());
    }
}
