-- Seata AT 模式回滚日志。每个参与 AT 事务的业务数据库都必须包含该表。
CREATE TABLE IF NOT EXISTS undo_log (
    id SERIAL NOT NULL,
    branch_id BIGINT NOT NULL,
    xid VARCHAR(128) NOT NULL,
    context VARCHAR(128) NOT NULL,
    rollback_info BYTEA NOT NULL,
    log_status INT NOT NULL,
    log_created TIMESTAMP(0) NOT NULL,
    log_modified TIMESTAMP(0) NOT NULL,
    CONSTRAINT pk_undo_log PRIMARY KEY (id),
    CONSTRAINT ux_undo_log UNIQUE (xid, branch_id)
);
CREATE INDEX IF NOT EXISTS ix_undo_log_created ON undo_log(log_created);

-- 身份服务拥有的 AI 生成配额及幂等预留记录。
-- 迁移期仍由 core-service 单点执行 Flyway，服务独立数据库后随 identity-service 迁移。
CREATE TABLE user_ai_quotas (
    user_id BIGINT PRIMARY KEY,
    remaining INT NOT NULL DEFAULT 20 CHECK (remaining >= 0),
    version INT NOT NULL DEFAULT 0,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE ai_quota_reservations (
    reservation_id VARCHAR(64) PRIMARY KEY,
    user_id BIGINT NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'RESERVED',
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_ai_quota_reservations_user
    ON ai_quota_reservations(user_id, created_at DESC);

-- AI 提交幂等表：相同用户和 Idempotency-Key 只创建一个工作流。
CREATE TABLE ai_generation_submissions (
    request_id VARCHAR(64) PRIMARY KEY,
    user_id BIGINT NOT NULL,
    session_id BIGINT NOT NULL,
    conversation_id BIGINT NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'ENQUEUED',
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_ai_generation_submissions_user
    ON ai_generation_submissions(user_id, created_at DESC);

-- Transactional Outbox：业务数据提交后再可靠投递 RabbitMQ。
CREATE TABLE mq_outbox (
    event_id VARCHAR(64) PRIMARY KEY,
    aggregate_type VARCHAR(64) NOT NULL,
    aggregate_id VARCHAR(64) NOT NULL,
    event_type VARCHAR(128) NOT NULL,
    payload TEXT NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    attempts INT NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    claimed_at TIMESTAMP WITH TIME ZONE,
    published_at TIMESTAMP WITH TIME ZONE,
    last_error TEXT,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_mq_outbox_pending
    ON mq_outbox(status, next_attempt_at, created_at);

-- Consumer Inbox：RabbitMQ 至少一次投递时防止重复执行昂贵的 LLM 工作流。
CREATE TABLE mq_inbox (
    message_id VARCHAR(64) PRIMARY KEY,
    event_type VARCHAR(128) NOT NULL,
    status VARCHAR(20) NOT NULL,
    attempts INT NOT NULL DEFAULT 1,
    last_error TEXT,
    received_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    completed_at TIMESTAMP WITH TIME ZONE,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_mq_inbox_status ON mq_inbox(status, updated_at);
