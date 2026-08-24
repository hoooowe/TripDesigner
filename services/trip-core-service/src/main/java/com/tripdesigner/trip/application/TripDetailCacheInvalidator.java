package com.tripdesigner.trip.application;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Evicts nested trip-detail cache entries after the surrounding transaction commits. */
@Slf4j
@Component
@RequiredArgsConstructor
public class TripDetailCacheInvalidator {

    private static final String CACHE_PREFIX = "trip:detail:";
    private final StringRedisTemplate redisTemplate;

    public void evictAfterCommit(Long tripId) {
        if (TransactionSynchronizationManager.isActualTransactionActive()
                && TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    evictNow(tripId);
                }
            });
        } else {
            evictNow(tripId);
        }
    }

    private void evictNow(Long tripId) {
        try {
            redisTemplate.delete(CACHE_PREFIX + tripId);
        } catch (Exception e) {
            log.warn("Failed to evict trip detail cache for {}: {}", tripId, e.getMessage());
        }
    }
}
