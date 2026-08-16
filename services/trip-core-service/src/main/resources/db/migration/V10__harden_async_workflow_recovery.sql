-- Outbox claim fencing: stale publishers may finish late, so every claim needs a token.
ALTER TABLE mq_outbox
    ADD COLUMN IF NOT EXISTS claim_token VARCHAR(64);

CREATE INDEX IF NOT EXISTS idx_mq_outbox_stale_sending
    ON mq_outbox(status, claimed_at)
    WHERE status = 'SENDING';

-- Inbox processing lease: a worker crash must not leave a message permanently PROCESSING.
ALTER TABLE mq_inbox
    ADD COLUMN IF NOT EXISTS processing_deadline TIMESTAMP WITH TIME ZONE;

UPDATE mq_inbox
SET processing_deadline = updated_at
WHERE status = 'PROCESSING' AND processing_deadline IS NULL;

CREATE INDEX IF NOT EXISTS idx_mq_inbox_processing_lease
    ON mq_inbox(status, processing_deadline)
    WHERE status = 'PROCESSING';
