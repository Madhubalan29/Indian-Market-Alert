package com.example.stockalert.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.UUID;

/**
 * RedisDeduplicator — ensures the same alert is never sent twice
 * within its configured dedup window.
 *
 * Key schema: "dedup:{userId}:{symbol}:{ruleType}" → "1"
 * TTL: configurable per rule (default 60 minutes)
 *
 * Also handles per-user rate limiting:
 * Key schema: "ratelimit:{userId}:{hourSlot}" → count
 * TTL: 1 hour (aligned to clock hour)
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RedisDeduplicator {

    private final StringRedisTemplate redis;

    private static final String DEDUP_PREFIX = "dedup:";
    private static final String RATE_LIMIT_PREFIX = "ratelimit:";

    /**
     * Check and claim a dedup slot.
     * Returns true if this alert should be sent (not a duplicate).
     * Returns false if an identical alert was sent within dedupWindowMinutes.
     */
    public boolean shouldSendAlert(UUID userId, String symbol, String ruleType, int dedupWindowMinutes) {
        String key = buildDedupKey(userId, symbol, ruleType);

        // SetIfAbsent = SETNX in Redis — atomic check-and-set
        Boolean isNew = redis.opsForValue().setIfAbsent(
                key,
                "1",
                Duration.ofMinutes(dedupWindowMinutes)
        );

        if (Boolean.TRUE.equals(isNew)) {
            log.debug("Dedup PASS: {} {} {} (window={}min)", userId, symbol, ruleType, dedupWindowMinutes);
            return true;
        } else {
            log.debug("Dedup BLOCK: {} {} {} — duplicate within window", userId, symbol, ruleType);
            return false;
        }
    }

    /**
     * Check per-user hourly rate limit.
     * Returns true if user is under their limit.
     * Increments the counter if allowed.
     */
    public boolean isWithinRateLimit(UUID userId, int maxPerHour) {
        String hourSlot = String.valueOf(System.currentTimeMillis() / 3_600_000); // 1-hour buckets
        String key = RATE_LIMIT_PREFIX + userId + ":" + hourSlot;

        Long current = redis.opsForValue().increment(key);
        if (current == 1) {
            // First alert this hour — set expiry
            redis.expire(key, Duration.ofHours(2)); // 2h to ensure cleanup even at hour boundaries
        }

        if (current != null && current <= maxPerHour) {
            log.debug("Rate limit OK: user={} count={}/{}", userId, current, maxPerHour);
            return true;
        } else {
            log.warn("Rate limit EXCEEDED: user={} count={}/{}", userId, current, maxPerHour);
            return false;
        }
    }

    /**
     * Mark a circuit breaker event as seen (for intraday dedup of same stock).
     * These use a longer window (4 hours) to prevent re-alerting the same circuit hit.
     */
    public boolean isNewCircuitEvent(String symbol, String circuitType) {
        String key = "circuit:" + symbol + ":" + circuitType;
        Boolean isNew = redis.opsForValue().setIfAbsent(key, "1", Duration.ofHours(4));
        return Boolean.TRUE.equals(isNew);
    }

    /**
     * Reset a specific dedup key (e.g., if user changes their rule threshold).
     */
    public void resetDedupKey(UUID userId, String symbol, String ruleType) {
        String key = buildDedupKey(userId, symbol, ruleType);
        redis.delete(key);
        log.info("Dedup key reset: {}", key);
    }

    /**
     * Get remaining TTL for a dedup key (for debugging).
     */
    public Long getDedupTtlSeconds(UUID userId, String symbol, String ruleType) {
        String key = buildDedupKey(userId, symbol, ruleType);
        return redis.getExpire(key);
    }

    /**
     * Get current alert count for a user in the current hour.
     */
    public Long getCurrentHourAlertCount(UUID userId) {
        String hourSlot = String.valueOf(System.currentTimeMillis() / 3_600_000);
        String key = RATE_LIMIT_PREFIX + userId + ":" + hourSlot;
        String val = redis.opsForValue().get(key);
        return val != null ? Long.parseLong(val) : 0L;
    }

    private String buildDedupKey(UUID userId, String symbol, String ruleType) {
        return DEDUP_PREFIX + userId + ":" + symbol + ":" + ruleType;
    }
}