package com.tripdesigner.ai.trip;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
@RequiredArgsConstructor
public class AiGenerationSubmissionRepository {

    private final JdbcTemplate jdbcTemplate;

    public Optional<AiGenerationSubmission> findByRequestId(String requestId) {
        List<AiGenerationSubmission> results = jdbcTemplate.query("""
                        SELECT request_id, user_id, session_id, conversation_id, quota_remaining
                        FROM ai_generation_submissions
                        WHERE request_id = ?
                        """,
                (rs, rowNum) -> new AiGenerationSubmission(
                        rs.getString("request_id"),
                        rs.getLong("user_id"),
                        rs.getLong("session_id"),
                        rs.getLong("conversation_id"),
                        rs.getInt("quota_remaining"),
                        true),
                requestId);
        return results.stream().findFirst();
    }

    public void save(AiGenerationSubmission submission) {
        jdbcTemplate.update("""
                        INSERT INTO ai_generation_submissions
                            (request_id, user_id, session_id, conversation_id, quota_remaining, status)
                        VALUES (?, ?, ?, ?, ?, 'ENQUEUED')
                        """,
                submission.requestId(),
                submission.userId(),
                submission.sessionId(),
                submission.conversationId(),
                submission.quotaRemaining());
    }
}
