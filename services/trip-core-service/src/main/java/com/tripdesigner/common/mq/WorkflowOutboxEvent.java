package com.tripdesigner.common.mq;

record WorkflowOutboxEvent(String eventId, String payload, int attempts, String claimToken) {
}
