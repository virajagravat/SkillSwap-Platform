package com.backend.review_service.service;

import com.backend.review_service.entity.OutboxEvent;
import com.backend.review_service.entity.OutboxPublishAttempt;
import com.backend.review_service.enums.OutboxStatus;
import com.backend.review_service.enums.PublishAttemptStatus;
import com.backend.review_service.repository.OutboxEventRepository;
import com.backend.review_service.repository.OutboxPublishAttemptRepository;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Manages atomic transactional state transitions for outbox claims, leases, attempts, and late confirmations.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OutboxStateService {

    private final OutboxEventRepository outboxEventRepository;
    private final OutboxPublishAttemptRepository attemptRepository;
    private final OutboxRetryPolicy retryPolicy;

    @Transactional
    public UUID beginAttempt(UUID eventId, UUID publisherId, long expectedClaimGeneration, Instant now) {
        OutboxEvent event = outboxEventRepository.findByIdForUpdate(eventId).orElse(null);
        if (event == null || event.getStatus() != OutboxStatus.PENDING) {
            return null;
        }
        if (!publisherId.equals(event.getClaimedBy()) || event.getClaimGeneration() != expectedClaimGeneration) {
            return null;
        }
        if (event.getLeaseUntil() == null || !event.getLeaseUntil().isAfter(now)) {
            return null;
        }
        if (retryPolicy.isRetryExhausted(event, now)) {
            markOutboxFailed(event, "RETRY_LIMIT_EXHAUSTED", "Maximum outbox retry limit reached");
            return null;
        }

        int nextAttemptNumber = event.getAttemptCount() + 1;
        event.setAttemptCount(nextAttemptNumber);
        outboxEventRepository.save(event);

        UUID attemptId = UUID.randomUUID();
        attemptRepository.save(OutboxPublishAttempt.builder()
                .attemptId(attemptId)
                .outboxEvent(event)
                .attemptNumber(nextAttemptNumber)
                .publisherId(publisherId)
                .claimGeneration(expectedClaimGeneration)
                .status(PublishAttemptStatus.IN_PROGRESS)
                .createdAt(now)
                .build());
        return attemptId;
    }

    @Transactional
    public boolean renewLeaseIfOwned(UUID eventId, UUID publisherId, long claimGeneration, Instant newLeaseUntil) {
        OutboxEvent event = outboxEventRepository.findByIdForUpdate(eventId).orElse(null);
        if (event == null || event.getStatus() != OutboxStatus.PENDING) {
            return false;
        }
        if (!publisherId.equals(event.getClaimedBy()) || event.getClaimGeneration() != claimGeneration) {
            return false;
        }
        event.setLeaseUntil(newLeaseUntil);
        outboxEventRepository.save(event);
        return true;
    }

    @Transactional
    public void recordConfirmed(UUID attemptId, Instant now) {
        OutboxPublishAttempt attempt = attemptRepository.findById(attemptId).orElse(null);
        if (attempt == null) {
            return;
        }
        if (attempt.getStatus() != PublishAttemptStatus.IN_PROGRESS
                && attempt.getStatus() != PublishAttemptStatus.OUTCOME_UNKNOWN) {
            return;
        }

        OutboxEvent event = outboxEventRepository.findByIdForUpdate(attempt.getOutboxEvent().getEventId())
                .orElse(null);
        if (event == null) {
            return;
        }

        attempt.setStatus(PublishAttemptStatus.CONFIRMED);
        attempt.setConfirmedAt(now);
        if (attempt.getCompletedAt() == null) {
            attempt.setCompletedAt(now);
        }
        attemptRepository.save(attempt);

        if (event.getStatus() == OutboxStatus.PENDING || event.getStatus() == OutboxStatus.FAILED) {
            event.setStatus(OutboxStatus.PUBLISHED);
            event.setPublishedAt(now);
            event.setNextAttemptAt(null);
            // Protect ownership fields if a newer claim generation already took ownership.
            if (event.getClaimGeneration() == attempt.getClaimGeneration()) {
                clearClaimFields(event);
            }
            outboxEventRepository.save(event);
        }
    }

    @Transactional
    public void recordFailure(
            UUID attemptId,
            long expectedClaimGeneration,
            String errorCode,
            String errorDetails,
            Instant now) {
        OutboxPublishAttempt attempt = attemptRepository.findById(attemptId).orElse(null);
        if (attempt == null || attempt.getStatus() != PublishAttemptStatus.IN_PROGRESS) {
            return;
        }

        OutboxEvent event = outboxEventRepository.findByIdForUpdate(attempt.getOutboxEvent().getEventId())
                .orElse(null);
        if (event == null) {
            return;
        }

        String truncatedDetails = truncate(errorDetails, 500);
        attempt.setStatus(PublishAttemptStatus.FAILED);
        attempt.setCompletedAt(now);
        attempt.setErrorCode(truncate(errorCode, 64));
        attempt.setErrorDetails(truncatedDetails);
        attemptRepository.save(attempt);

        if (event.getStatus() == OutboxStatus.PUBLISHED) {
            return;
        }
        if (event.getStatus() == OutboxStatus.PENDING && event.getClaimGeneration() == expectedClaimGeneration) {
            applyRetryOrFail(event, truncate(errorCode, 64), truncatedDetails, now);
        }
    }

    @Transactional
    public void recordUnknownOutcome(
            UUID attemptId,
            long expectedClaimGeneration,
            String errorCode,
            String errorDetails,
            Instant now) {
        OutboxPublishAttempt attempt = attemptRepository.findById(attemptId).orElse(null);
        if (attempt == null || attempt.getStatus() != PublishAttemptStatus.IN_PROGRESS) {
            return;
        }

        OutboxEvent event = outboxEventRepository.findByIdForUpdate(attempt.getOutboxEvent().getEventId())
                .orElse(null);
        if (event == null) {
            return;
        }

        String truncatedDetails = truncate(errorDetails, 500);
        attempt.setStatus(PublishAttemptStatus.OUTCOME_UNKNOWN);
        attempt.setCompletedAt(now);
        attempt.setErrorCode(truncate(errorCode, 64));
        attempt.setErrorDetails(truncatedDetails);
        attemptRepository.save(attempt);

        if (event.getStatus() == OutboxStatus.PUBLISHED) {
            return;
        }
        if (event.getStatus() == OutboxStatus.PENDING && event.getClaimGeneration() == expectedClaimGeneration) {
            applyRetryOrFail(event, truncate(errorCode, 64), truncatedDetails, now);
        }
    }

    @Transactional
    public void releaseUnstartedClaim(UUID eventId, UUID publisherId, long expectedClaimGeneration) {
        OutboxEvent event = outboxEventRepository.findByIdForUpdate(eventId).orElse(null);
        if (event == null || event.getStatus() != OutboxStatus.PENDING) {
            return;
        }
        if (publisherId.equals(event.getClaimedBy()) && event.getClaimGeneration() == expectedClaimGeneration) {
            clearClaimFields(event);
            outboxEventRepository.save(event);
        }
    }

    @Transactional
    public int recoverStaleInProgressAttempts(Instant now) {
        List<OutboxPublishAttempt> staleAttempts = attemptRepository.findStaleAttemptsWithExpiredLease(
                PublishAttemptStatus.IN_PROGRESS, now);
        int recoveredCount = 0;

        for (OutboxPublishAttempt stale : staleAttempts) {
            OutboxEvent event = outboxEventRepository.findByIdForUpdate(stale.getOutboxEvent().getEventId())
                    .orElse(null);
            if (event == null || stale.getStatus() != PublishAttemptStatus.IN_PROGRESS) {
                continue;
            }
            if (event.getLeaseUntil() == null || !event.getLeaseUntil().isBefore(now)) {
                continue;
            }
            if (stale.getClaimGeneration() != event.getClaimGeneration()) {
                continue;
            }

            stale.setStatus(PublishAttemptStatus.OUTCOME_UNKNOWN);
            stale.setCompletedAt(now);
            stale.setErrorCode("LEASE_EXPIRED");
            stale.setErrorDetails("Publisher lease expired before attempt outcome was recorded");
            attemptRepository.save(stale);

            if (event.getStatus() == OutboxStatus.PENDING) {
                applyRetryOrFail(event, "LEASE_EXPIRED", "Stale attempt recovered after lease expiry", now);
            }
            recoveredCount++;
        }
        return recoveredCount;
    }

    private void applyRetryOrFail(OutboxEvent event, String errorCode, String details, Instant now) {
        if (event.getFirstFailedAt() == null) {
            event.setFirstFailedAt(now);
        }
        if (retryPolicy.isRetryExhausted(event, now)) {
            markOutboxFailed(event, errorCode, details);
            return;
        }
        event.setLastError(truncate(errorCode + ": " + details, 512));
        event.setNextAttemptAt(retryPolicy.calculateNextAttemptAt(event.getAttemptCount(), now));
        clearClaimFields(event);
        outboxEventRepository.save(event);
    }

    private void markOutboxFailed(OutboxEvent event, String errorCode, String details) {
        event.setStatus(OutboxStatus.FAILED);
        event.setLastError(truncate(errorCode + ": " + details, 512));
        event.setNextAttemptAt(null);
        clearClaimFields(event);
        outboxEventRepository.save(event);
    }

    private void clearClaimFields(OutboxEvent event) {
        event.setClaimedBy(null);
        event.setClaimedAt(null);
        event.setLeaseUntil(null);
    }

    private String truncate(String value, int maxLen) {
        if (value == null) {
            return null;
        }
        return value.length() <= maxLen ? value : value.substring(0, maxLen);
    }
}
