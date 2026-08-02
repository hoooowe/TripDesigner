package com.tripdesigner.integration.identity;

import com.tripdesigner.common.response.Result;
import com.tripdesigner.user.api.internal.AiQuotaReservationVo;
import com.tripdesigner.user.api.internal.ReserveAiQuotaRequest;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;

@FeignClient(name = "trip-identity-service", contextId = "identityQuotaClient")
public interface IdentityQuotaClient {

    @PostMapping("/internal/ai-quotas/{userId}/reservations")
    Result<AiQuotaReservationVo> reserve(
            @PathVariable("userId") Long userId,
            @RequestBody ReserveAiQuotaRequest request,
            @RequestHeader("X-Internal-Token") String internalToken);
}
