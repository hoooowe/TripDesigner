CREATE TABLE IF NOT EXISTS distributed_job_locks (
    job_name        VARCHAR(100) PRIMARY KEY,
    owner_id        VARCHAR(100) NOT NULL,
    locked_until    TIMESTAMPTZ NOT NULL,
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS price_alerts (
    id              BIGSERIAL PRIMARY KEY,
    monitor_id      BIGINT NOT NULL UNIQUE REFERENCES price_monitors(id) ON DELETE CASCADE,
    user_id         BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    departure       VARCHAR(100),
    destination     VARCHAR(100) NOT NULL,
    monitor_type    VARCHAR(20) NOT NULL,
    current_price   NUMERIC(12, 2) NOT NULL,
    target_price    NUMERIC(12, 2) NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    read_at         TIMESTAMPTZ
);

CREATE INDEX IF NOT EXISTS idx_price_alerts_user_created
    ON price_alerts(user_id, created_at DESC);
