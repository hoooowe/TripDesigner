package com.tripdesigner.user.api.internal;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ReserveAiQuotaRequest(
        @NotBlank
        @Size(max = 64)
        String reservationId) {
}
