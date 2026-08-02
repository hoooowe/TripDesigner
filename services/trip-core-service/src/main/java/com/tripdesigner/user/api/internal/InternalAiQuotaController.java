package com.tripdesigner.user.api.internal;

import com.tripdesigner.common.response.Result;
import com.tripdesigner.user.application.AiQuotaAppService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/internal/ai-quotas")
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "trip.api.identity", name = "enabled",
        havingValue = "true", matchIfMissing = true)
public class InternalAiQuotaController {

    private final AiQuotaAppService quotaAppService;
    private final InternalRequestAuthenticator authenticator;

    @PostMapping("/{userId}/reservations")
    public Result<AiQuotaReservationVo> reserve(
            @PathVariable Long userId,
            @Valid @RequestBody ReserveAiQuotaRequest request,
            @RequestHeader(value = "X-Internal-Token", required = false) String internalToken) {
        authenticator.verify(internalToken);
        return Result.success(quotaAppService.reserve(userId, request.reservationId()));
    }
}
