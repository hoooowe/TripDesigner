-- 幂等重放时仍应返回首次提交后的真实剩余额度。
ALTER TABLE ai_generation_submissions
    ADD COLUMN quota_remaining INT NOT NULL DEFAULT 0;
