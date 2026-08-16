package com.tripdesigner.ai.trip.workflow;

import java.time.Instant;
import java.util.Optional;

/**
 * 工作流会话仓储接口。
 *
 * 定义工作流会话的持久化操作：
 * - save: 创建或更新会话
 * - findById: 根据 ID 查找
 * - updateStatus: 更新状态（用于标记失败）
 * - complete: 标记为完成（设置 completedAt）
 * - deleteByConversationId: 根据对话ID删除关联的工作流会话
 */
public interface WorkflowSessionRepository {
    WorkflowSession save(WorkflowSession session);
    Optional<WorkflowSession> findById(Long id);
    Optional<WorkflowSession> findLatestActiveByUserId(Long userId);
    /** 仅允许活跃态（PENDING/RUNNING）进入终态，返回是否成功获得状态迁移权。 */
    boolean updateStatus(Long id, WorkflowStatus status, String errorMessage);
    /** 仅允许活跃态完成，避免与取消/失败并发时覆盖既有终态。 */
    boolean complete(Long id, Instant completedAt);
    void deleteByConversationId(Long conversationId);
}
