package com.backend.review_service.service;

import com.backend.review_service.entity.OutboxEvent;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.concurrent.ThreadLocalRandom;
import org.springframework.stereotype.Component;

/**
 * Implements the finalized Outbox retry policy (10s-120s Modified Full Jitter, 10 attempts, 30 min max).
 */
@Component
public class OutboxRetryPolicy {

    public static final int MAX_ATTEMPTS = 10;
    public static final long INITIAL_DELAY_SECONDS = 10L;
    public static final long MAX_DELAY_SECONDS = 120L;
    public static final long MAX_RETRY_DURATION_MINUTES = 30L;

    public boolean isRetryExhausted(OutboxEvent event, Instant now) {
        if (event.getAttemptCount() >= MAX_ATTEMPTS) {
            return true;
        }
        Instant firstFailedAt = event.getFirstFailedAt();
        return firstFailedAt != null
                && !now.isBefore(firstFailedAt.plus(MAX_RETRY_DURATION_MINUTES, ChronoUnit.MINUTES));
    }

    /**
     * Calculates next retry timestamp using Modified Full Jitter between 10 and 120 seconds.
     */
    public Instant calculateNextAttemptAt(int attemptNumber, Instant now) {
        long delaySeconds = calculateDelaySeconds(attemptNumber);
        return now.plusSeconds(delaySeconds);
    }

    public long calculateDelaySeconds(int retryNumber) {
        int effectiveRetry = Math.max(1, retryNumber);
        long multiplier = 1L << Math.min(effectiveRetry - 1, 10);
        long baseDelay = Math.min(INITIAL_DELAY_SECONDS * multiplier, MAX_DELAY_SECONDS);
        long jitterRange = Math.max(0L, baseDelay - INITIAL_DELAY_SECONDS);
        long randomOffset = jitterRange == 0L ? 0L : ThreadLocalRandom.current().nextLong(jitterRange + 1);
        return Math.min(MAX_DELAY_SECONDS, Math.max(INITIAL_DELAY_SECONDS, INITIAL_DELAY_SECONDS + randomOffset));
    }

    public Duration maxRetryWindow() {
        return Duration.ofMinutes(MAX_RETRY_DURATION_MINUTES);
    }
}
