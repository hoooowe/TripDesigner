package com.tripdesigner.ai.trip;

public record AiGenerationSubmission(
        String requestId,
        Long userId,
        Long sessionId,
        Long conversationId,
        int quotaRemaining,
        boolean duplicate) {
}
