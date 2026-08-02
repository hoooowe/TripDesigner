package com.tripdesigner.common.mq;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class WorkflowOutboxService {

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;

    public void enqueue(WorkflowTaskMessage task) {
        try {
            jdbcTemplate.update("""
                            INSERT INTO mq_outbox
                                (event_id, aggregate_type, aggregate_id, event_type, payload)
                            VALUES (?, 'WORKFLOW_SESSION', ?, 'AI_WORKFLOW_REQUESTED', ?)
                            """,
                    task.getMessageId(),
                    String.valueOf(task.getSessionId()),
                    objectMapper.writeValueAsString(task));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("failed to serialize workflow outbox event", e);
        }
    }
}
