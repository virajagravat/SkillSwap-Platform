package com.backend.review_service.messaging;

import com.backend.review_service.config.RabbitMQConfig;
import com.backend.review_service.entity.OutboxEvent;
import com.backend.review_service.repository.OutboxClaimRepository;
import com.backend.review_service.service.OutboxStateService;
import jakarta.annotation.PreDestroy;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.MessagePostProcessor;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * Sequentially publishes claimed PostgreSQL outbox events to RabbitMQ with lease renewal and confirms.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OutboxPublisher {

    public static final int BATCH_SIZE = 25;
    public static final Duration INITIAL_LEASE = Duration.ofSeconds(60);
    public static final Duration LEASE_RENEWAL_INTERVAL = Duration.ofSeconds(20);
    public static final Duration MAX_LEASE_RENEWAL_DURATION = Duration.ofMinutes(5);
    public static final long DEFAULT_PUBLISH_TIMEOUT_MS = 10_000L;

    private final UUID publisherId = UUID.randomUUID();
    private final AtomicBoolean shuttingDown = new AtomicBoolean(false);
    private final ScheduledExecutorService renewalExecutor = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "outbox-lease-renewer");
        t.setDaemon(true);
        return t;
    });

    private final OutboxClaimRepository outboxClaimRepository;
    private final OutboxStateService outboxStateService;
    private final RabbitTemplate rabbitTemplate;
    private final JsonMapper jsonMapper;

    @Value("${outbox.publisher.enabled:true}")
    private boolean publisherEnabled;

    @Value("${outbox.publisher.publish-timeout-ms:" + DEFAULT_PUBLISH_TIMEOUT_MS + "}")
    private long publishTimeoutMs = DEFAULT_PUBLISH_TIMEOUT_MS;

    @Scheduled(fixedDelay = 5000)
    public void scheduledPollAndPublish() {
        if (!publisherEnabled || shuttingDown.get()) {
            return;
        }
        pollAndPublish();
    }

    public void pollAndPublish() {
        if (shuttingDown.get()) {
            return;
        }

        Instant now = Instant.now();
        try {
            outboxStateService.recoverStaleInProgressAttempts(now);
        } catch (Exception ex) {
            log.warn("Stale outbox attempt recovery failed (will retry next poll): {}", ex.getMessage());
        }

        List<OutboxEvent> claimedBatch;
        try {
            claimedBatch = outboxClaimRepository.claimNextBatch(
                    publisherId, BATCH_SIZE, now, now.plus(INITIAL_LEASE));
        } catch (Exception ex) {
            log.warn("Database outbox claim failed (will retry in 5s): {}", ex.getMessage());
            return;
        }

        for (int i = 0; i < claimedBatch.size(); i++) {
            OutboxEvent event = claimedBatch.get(i);
            if (shuttingDown.get()) {
                releaseRemainingClaims(claimedBatch, i);
                break;
            }
            try {
                processSingleClaimedEvent(event);
            } catch (Exception ex) {
                log.error("Unexpected error processing outbox eventId={}: {}",
                        event.getEventId(), ex.getMessage());
            }
        }
    }

    private void processSingleClaimedEvent(OutboxEvent event) {
        Instant attemptStart = Instant.now();
        UUID attemptId = outboxStateService.beginAttempt(
                event.getEventId(), publisherId, event.getClaimGeneration(), attemptStart);
        if (attemptId == null) {
            return;
        }

        ScheduledFuture<?> renewalFuture = startLeaseRenewalTask(event);
        try {
            ExpiryEventPayload payload = jsonMapper.readValue(event.getPayload(), ExpiryEventPayload.class);
            long delayMillis = computeDelayMillis(payload.getDeadlineAt(), Instant.now());

            CorrelationData correlationData = new CorrelationData(attemptId.toString());
            MessagePostProcessor postProcessor = msg -> {
                msg.getMessageProperties().setExpiration(String.valueOf(delayMillis));
                msg.getMessageProperties().setMessageId(event.getEventId().toString());
                return msg;
            };

            rabbitTemplate.convertAndSend(
                    RabbitMQConfig.REVIEW_EXPIRY_EXCHANGE,
                    RabbitMQConfig.REVIEW_EXPIRY_DELAY_ROUTING_KEY,
                    payload,
                    postProcessor,
                    correlationData);

            // Attach late-confirm handler in case broker confirm arrives after timeout.
            correlationData.getFuture().whenComplete((confirm, throwable) -> {
                if (throwable == null && confirm != null && confirm.ack()) {
                    outboxStateService.recordConfirmed(attemptId, Instant.now());
                }
            });

            CorrelationData.Confirm confirm = correlationData.getFuture()
                    .get(publishTimeoutMs, TimeUnit.MILLISECONDS);
            Instant completedAt = Instant.now();
            if (confirm != null && confirm.ack()) {
                outboxStateService.recordConfirmed(attemptId, completedAt);
            } else {
                String reason = confirm != null && confirm.reason() != null
                        ? confirm.reason()
                        : "Broker returned NACK";
                outboxStateService.recordFailure(
                        attemptId, event.getClaimGeneration(), "BROKER_NACK", reason, completedAt);
            }
        } catch (TimeoutException ex) {
            outboxStateService.recordUnknownOutcome(
                    attemptId,
                    event.getClaimGeneration(),
                    "PUBLISH_TIMEOUT",
                    "Timed out waiting for RabbitMQ publisher confirmation",
                    Instant.now());
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            outboxStateService.recordUnknownOutcome(
                    attemptId,
                    event.getClaimGeneration(),
                    "INTERRUPTED",
                    "Publisher interrupted while waiting for confirmation",
                    Instant.now());
        } catch (Exception ex) {
            outboxStateService.recordFailure(
                    attemptId,
                    event.getClaimGeneration(),
                    "PUBLISH_ERROR",
                    ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName(),
                    Instant.now());
        } finally {
            renewalFuture.cancel(false);
        }
    }

    private ScheduledFuture<?> startLeaseRenewalTask(OutboxEvent event) {
        Instant initialClaimedAt = event.getClaimedAt() != null ? event.getClaimedAt() : Instant.now();
        Instant renewalDeadline = initialClaimedAt.plus(MAX_LEASE_RENEWAL_DURATION);

        return renewalExecutor.scheduleAtFixedRate(() -> {
            Instant now = Instant.now();
            if (!now.isBefore(renewalDeadline) || shuttingDown.get()) {
                return;
            }
            try {
                outboxStateService.renewLeaseIfOwned(
                        event.getEventId(),
                        publisherId,
                        event.getClaimGeneration(),
                        now.plus(INITIAL_LEASE));
            } catch (Exception ex) {
                log.warn("Lease renewal failed for eventId={}: {}", event.getEventId(), ex.getMessage());
            }
        }, LEASE_RENEWAL_INTERVAL.toSeconds(), LEASE_RENEWAL_INTERVAL.toSeconds(), TimeUnit.SECONDS);
    }

    private long computeDelayMillis(Instant deadlineAt, Instant now) {
        if (deadlineAt == null || !deadlineAt.isAfter(now)) {
            return 1000L;
        }
        return Math.max(1000L, Duration.between(now, deadlineAt).toMillis());
    }

    private void releaseRemainingClaims(List<OutboxEvent> batch, int startIndex) {
        for (int j = startIndex; j < batch.size(); j++) {
            OutboxEvent pending = batch.get(j);
            try {
                outboxStateService.releaseUnstartedClaim(
                        pending.getEventId(), publisherId, pending.getClaimGeneration());
            } catch (Exception ex) {
                log.warn("Failed to release unstarted claim eventId={}: {}",
                        pending.getEventId(), ex.getMessage());
            }
        }
    }

    @PreDestroy
    public void shutdown() {
        shuttingDown.set(true);
        renewalExecutor.shutdownNow();
    }
}
