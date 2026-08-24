package com.tripdesigner.ai.trip;

import com.tripdesigner.ai.trip.agent.WorkflowEngine;
import com.tripdesigner.ai.trip.agent.WorkflowSessionSetupService;
import com.tripdesigner.common.exception.BizException;
import com.tripdesigner.common.mq.WorkflowOutboxService;
import com.tripdesigner.common.mq.WorkflowTaskMessage;
import com.tripdesigner.common.response.ResultCode;
import io.seata.spring.annotation.GlobalTransactional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AiGenerationSubmissionService {

    private final AiQuotaGateway quotaGateway;
    private final WorkflowSessionSetupService setupService;
    private final AiGenerationSubmissionRepository submissionRepository;
    private final WorkflowOutboxService outboxService;

    /**
     * 全局事务边界：
     * 1. identity-service 预留一次 AI 配额；
     * 2. core-service 创建对话和工作流会话；
     * 3. core-service 写入幂等提交记录与 MQ Outbox。
     *
     * 任一步骤失败，Seata 驱动两个服务的数据库分支一起回滚。
     */
    @GlobalTransactional(name = "submit-ai-workflow", rollbackFor = Exception.class)
    @Transactional
    public AiGenerationSubmission submit(
            Long userId,
            String userEmail,
            Long conversationId,
            String prompt,
            String requestId) {
        submissionRepository.lockRequestId(requestId);
        AiGenerationSubmission existing = submissionRepository.findByRequestId(requestId)
                .orElse(null);
        if (existing != null) {
            if (!userId.equals(existing.userId())) {
                throw new BizException(ResultCode.COMMON_BAD_REQUEST,
                        "idempotency key already belongs to another user");
            }
            return existing;
        }

        AiQuotaGateway.QuotaReservation quota = quotaGateway.reserve(userId, requestId);
        WorkflowEngine.SetupResult setup = setupService.setup(userId, conversationId, prompt);

        AiGenerationSubmission submission = new AiGenerationSubmission(
                requestId,
                userId,
                setup.sessionId(),
                setup.conversationId(),
                quota.remaining(),
                false);
        submissionRepository.save(submission);

        outboxService.enqueue(WorkflowTaskMessage.builder()
                .messageId(requestId)
                .sessionId(setup.sessionId())
                .conversationId(setup.conversationId())
                .userId(userId)
                .userEmail(userEmail)
                .userRequest(prompt)
                .createdAtEpochMillis(System.currentTimeMillis())
                .build());
        return submission;
    }
}
