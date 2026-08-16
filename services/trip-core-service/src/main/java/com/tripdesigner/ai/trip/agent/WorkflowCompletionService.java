package com.tripdesigner.ai.trip.agent;

import com.tripdesigner.ai.trip.workflow.WorkflowSessionRepository;
import com.tripdesigner.common.exception.BizException;
import com.tripdesigner.common.response.ResultCode;
import com.tripdesigner.conversation.api.dto.AddMessageRequest;
import com.tripdesigner.conversation.application.ConversationAppService;
import com.tripdesigner.conversation.domain.ConversationRole;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;

/**
 * 工作流完成阶段的事务边界。
 *
 * 对话结果与工作流完成状态必须在同一事务内提交，避免出现“消息已写入但会话仍在运行”
 * 或“会话已完成但结果消息缺失”的半完成状态。该逻辑放在独立 Bean 中，确保
 * {@link Transactional} 能经过 Spring AOP 代理生效。
 */
@Service
@RequiredArgsConstructor
public class WorkflowCompletionService {

    private final ConversationAppService conversationAppService;
    private final WorkflowSessionRepository sessionRepository;
    private final JdbcTemplate jdbcTemplate;

    @Transactional
    public void complete(Long sessionId, Long conversationId, String summary, String metadata) {
        int claimed = jdbcTemplate.update("""
                INSERT INTO workflow_completions(session_id)
                VALUES (?)
                ON CONFLICT (session_id) DO NOTHING
                """, sessionId);
        if (claimed == 0) {
            return;
        }
        conversationAppService.addMessage(conversationId,
                AddMessageRequest.builder()
                        .role(ConversationRole.ASSISTANT)
                        .content(summary)
                        .metadata(metadata)
                        .build());
        if (!sessionRepository.complete(sessionId, Instant.now())) {
            throw new BizException(ResultCode.AI_GENERATION_FAILED,
                    "workflow is no longer active: " + sessionId);
        }
    }
}
