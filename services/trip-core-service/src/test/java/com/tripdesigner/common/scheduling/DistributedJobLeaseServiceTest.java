package com.tripdesigner.common.scheduling;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DistributedJobLeaseServiceTest {

    @Mock private JdbcTemplate jdbcTemplate;

    @Test
    void tryAcquire_reflectsAtomicDatabaseClaimResult() {
        DistributedJobLeaseService service = new DistributedJobLeaseService(jdbcTemplate);
        when(jdbcTemplate.update(anyString(), anyString(), anyString(), anyLong()))
                .thenReturn(1, 0);

        assertTrue(service.tryAcquire("price-scan", "node-a", 300));
        assertFalse(service.tryAcquire("price-scan", "node-b", 300));
    }
}
