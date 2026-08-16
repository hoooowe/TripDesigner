package com.tripdesigner.common.scheduling;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** PostgreSQL 持久化任务租约，避免多实例重复执行同一个定时任务。 */
@Service
@RequiredArgsConstructor
public class DistributedJobLeaseService {

    private final JdbcTemplate jdbcTemplate;

    @Transactional
    public boolean tryAcquire(String jobName, String ownerId, long leaseSeconds) {
        return jdbcTemplate.update("""
                INSERT INTO distributed_job_locks(job_name, owner_id, locked_until)
                VALUES (?, ?, CURRENT_TIMESTAMP + (? * INTERVAL '1 second'))
                ON CONFLICT (job_name) DO UPDATE
                SET owner_id = EXCLUDED.owner_id,
                    locked_until = EXCLUDED.locked_until,
                    updated_at = CURRENT_TIMESTAMP
                WHERE distributed_job_locks.locked_until < CURRENT_TIMESTAMP
                """, jobName, ownerId, Math.max(30, leaseSeconds)) == 1;
    }

    @Transactional
    public void release(String jobName, String ownerId) {
        jdbcTemplate.update("""
                UPDATE distributed_job_locks
                SET locked_until = CURRENT_TIMESTAMP, updated_at = CURRENT_TIMESTAMP
                WHERE job_name = ? AND owner_id = ?
                """, jobName, ownerId);
    }
}
