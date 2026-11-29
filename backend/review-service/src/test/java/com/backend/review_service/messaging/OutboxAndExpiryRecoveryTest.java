package com.backend.review_service.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.backend.review_service.config.RabbitMQConfig;
import com.backend.review_service.entity.OutboxEvent;
import com.backend.review_service.entity.OutboxPublishAttempt;
import com.backend.review_service.entity.Review;
import com.backend.review_service.enums.OutboxStatus;
import com.backend.review_service.enums.PublishAttemptStatus;
import com.backend.review_service.enums.ReviewStatus;
import com.backend.review_service.exception.NonRetryableEventException;
import com.backend.review_service.repository.ConsumerInboxEventRepository;
import com.backend.review_service.repository.OutboxClaimRepository;
import com.backend.review_service.repository.OutboxEventRepository;
import com.backend.review_service.repository.OutboxPublishAttemptRepository;
import com.backend.review_service.repository.ReviewEligibleSkillRepository;
import com.backend.review_service.repository.ReviewRepository;
import com.backend.review_service.scheduler.ExpiryRecoveryScheduler;
import com.backend.review_service.service.OutboxRetryPolicy;
import com.backend.review_service.service.OutboxStateService;
import com.backend.review_service.service.ReviewExpiryService;
import com.backend.review_service.service.SessionCompletionService;
import com.rabbitmq.client.Channel;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest
class OutboxAndExpiryRecoveryTest {

    @Autowired
    private OutboxRetryPolicy retryPolicy;

    @Autowired
    private OutboxClaimRepository outboxClaimRepository;

    @Autowired
    private OutboxStateService outboxStateService;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private OutboxPublishAttemptRepository attemptRepository;

    @Autowired
    private SessionCompletionService sessionCompletionService;

    @Autowired
    private ReviewExpiryService reviewExpiryService;

    @Autowired
    private ExpiryRecoveryScheduler recoveryScheduler;

    @Autowired
    private ReviewRepository reviewRepository;

    @Autowired
    private ReviewEligibleSkillRepository eligibleSkillRepository;

    @Autowired
    private ConsumerInboxEventRepository inboxRepository;

    @BeforeEach
    void cleanDb() {
        attemptRepository.deleteAll();
        outboxEventRepository.deleteAll();
        eligibleSkillRepository.deleteAll();
        reviewRepository.deleteAll();
        inboxRepository.deleteAll();
    }

    @Test
    void retryPolicyModifiedFullJitterRespectsBoundsAndLimits() {
        for (int retry = 1; retry <= 10; retry++) {
            long delay = retryPolicy.calculateDelaySeconds(retry);
            assertThat(delay).isBetween(10L, 120L);
        }

        Instant now = Instant.now();
        OutboxEvent exhaustedByCount = OutboxEvent.builder().attemptCount(10).build();
        assertThat(retryPolicy.isRetryExhausted(exhaustedByCount, now)).isTrue();

        OutboxEvent exhaustedByWindow = OutboxEvent.builder()
                .attemptCount(2)
                .firstFailedAt(now.minus(30, ChronoUnit.MINUTES))
                .build();
        assertThat(retryPolicy.isRetryExhausted(exhaustedByWindow, now)).isTrue();
    }

    @Test
    void claimLeaseStaleRecoveryAndLateConfirmationProtectOwnership() {
        UUID eventId = UUID.randomUUID();
        outboxEventRepository.save(OutboxEvent.builder()
                .eventId(eventId)
                .aggregateType("EXCHANGE")
                .aggregateId(UUID.randomUUID())
                .eventType("REVIEW_EXPIRY_DUE")
                .payload("{\"eventId\":\"" + eventId + "\"}")
                .status(OutboxStatus.PENDING)
                .attemptCount(0)
                .claimGeneration(0L)
                .build());

        UUID publisher1 = UUID.randomUUID();
        UUID publisher2 = UUID.randomUUID();
        Instant t0 = Instant.now();

        // Publisher 1 claims; Publisher 2 gets nothing while lease is active
        List<OutboxEvent> p1Claims = outboxClaimRepository.claimNextBatch(
                publisher1, 25, t0, t0.plusSeconds(60));
        assertThat(p1Claims).hasSize(1);
        assertThat(p1Claims.get(0).getClaimGeneration()).isEqualTo(1L);

        List<OutboxEvent> p2Claims = outboxClaimRepository.claimNextBatch(
                publisher2, 25, t0.plusSeconds(10), t0.plusSeconds(70));
        assertThat(p2Claims).isEmpty();

        // Publisher 1 starts attempt 1 and crashes before recording outcome
        UUID attempt1Id = outboxStateService.beginAttempt(eventId, publisher1, 1L, t0.plusSeconds(1));
        assertThat(attempt1Id).isNotNull();

        // After lease expires, stale recovery marks attempt1 OUTCOME_UNKNOWN without incrementing attemptCount
        int recovered = outboxStateService.recoverStaleInProgressAttempts(t0.plusSeconds(65));
        assertThat(recovered).isEqualTo(1);
        OutboxPublishAttempt staleAttempt = attemptRepository.findById(attempt1Id).orElseThrow();
        assertThat(staleAttempt.getStatus()).isEqualTo(PublishAttemptStatus.OUTCOME_UNKNOWN);
        OutboxEvent afterRecovery = outboxEventRepository.findById(eventId).orElseThrow();
        assertThat(afterRecovery.getAttemptCount()).isEqualTo(1);
        assertThat(afterRecovery.getClaimedBy()).isNull();
        assertThat(afterRecovery.getNextAttemptAt()).isNotNull();

        // Publisher 2 reclaims once nextAttemptAt is due -> claimGeneration increments to 2
        Instant tReclaim = afterRecovery.getNextAttemptAt().plusSeconds(1);
        List<OutboxEvent> p2Reclaim = outboxClaimRepository.claimNextBatch(
                publisher2, 25, tReclaim, tReclaim.plusSeconds(60));
        assertThat(p2Reclaim).hasSize(1);
        assertThat(p2Reclaim.get(0).getClaimGeneration()).isEqualTo(2L);

        // Late positive confirm from attempt1 arrives -> reconciles PUBLISHED but NEVER overwrites p2's generation
        outboxStateService.recordConfirmed(attempt1Id, tReclaim.plusSeconds(2));
        OutboxEvent finalEvent = outboxEventRepository.findById(eventId).orElseThrow();
        assertThat(finalEvent.getStatus()).isEqualTo(OutboxStatus.PUBLISHED);
        assertThat(finalEvent.getClaimGeneration()).isEqualTo(2L);
        assertThat(attemptRepository.findById(attempt1Id).orElseThrow().getStatus())
                .isEqualTo(PublishAttemptStatus.CONFIRMED);
    }

    @Test
    void retryExhaustionTransitionsOutboxEventToFailed() {
        UUID eventId = UUID.randomUUID();
        outboxEventRepository.save(OutboxEvent.builder()
                .eventId(eventId)
                .aggregateType("EXCHANGE")
                .aggregateId(UUID.randomUUID())
                .eventType("REVIEW_EXPIRY_DUE")
                .payload("{}")
                .status(OutboxStatus.PENDING)
                .attemptCount(9)
                .firstFailedAt(Instant.now().minus(5, ChronoUnit.MINUTES))
                .claimGeneration(0L)
                .build());

        UUID publisher = UUID.randomUUID();
        Instant now = Instant.now();
        List<OutboxEvent> claimed = outboxClaimRepository.claimNextBatch(
                publisher, 25, now, now.plusSeconds(60));
        assertThat(claimed).hasSize(1);

        UUID attemptId = outboxStateService.beginAttempt(eventId, publisher, 1L, now.plusSeconds(1));
        outboxStateService.recordFailure(attemptId, 1L, "BROKER_NACK", "Queue full", now.plusSeconds(2));

        OutboxEvent failed = outboxEventRepository.findById(eventId).orElseThrow();
        assertThat(failed.getStatus()).isEqualTo(OutboxStatus.FAILED);
        assertThat(failed.getAttemptCount()).isEqualTo(10);
        assertThat(outboxClaimRepository.claimNextBatch(
                publisher, 25, now.plus(5, ChronoUnit.MINUTES), now.plus(6, ChronoUnit.MINUTES))).isEmpty();
    }

    @Test
    void earlyExpiryEventIsIgnoredAndSchedulerRecoversMissedOverdueExchange() {
        UUID exchangeId = UUID.randomUUID();
        Instant completedAt = Instant.now();
        sessionCompletionService.processSessionCompleted(SessionCompletedEvent.builder()
                .eventId(UUID.randomUUID())
                .exchangeId(exchangeId)
                .completedAt(completedAt)
                .participantIds(List.of(10L, 20L))
                .build());

        UUID expiryEventId = UUID.randomUUID();
        boolean processed = reviewExpiryService.processExpiryEvent(ExpiryEventPayload.builder()
                .eventId(expiryEventId)
                .exchangeId(exchangeId)
                .deadlineAt(completedAt.plus(5, ChronoUnit.DAYS))
                .build());
        assertThat(processed).isFalse();
        assertThat(inboxRepository.existsByEventId(expiryEventId)).isFalse();
        assertThat(reviewRepository.findByExchangeId(exchangeId))
                .allSatisfy(r -> assertThat(r.getStatus()).isEqualTo(ReviewStatus.PENDING));

        // Force reviews overdue and verify 1-minute recovery scheduler expires them
        List<Review> reviews = reviewRepository.findByExchangeId(exchangeId);
        reviews.forEach(r -> r.setDeadlineAt(Instant.now().minus(2, ChronoUnit.MINUTES)));
        reviewRepository.saveAll(reviews);

        int recoveredCount = recoveryScheduler.runRecovery();
        assertThat(recoveredCount).isEqualTo(1);
        assertThat(reviewRepository.findByExchangeId(exchangeId))
                .allSatisfy(r -> assertThat(r.getStatus()).isEqualTo(ReviewStatus.EXPIRED));
    }

    @Test
    void consumerRetryHelperRoutesBoundedRetriesAndDirectDlq() throws Exception {
        RabbitTemplate mockRabbit = mock(RabbitTemplate.class);
        Channel mockChannel = mock(Channel.class);
        ConsumerRetryHelper helper = new ConsumerRetryHelper(mockRabbit);

        MessageProperties props = new MessageProperties();
        Message msg = new Message("{}".getBytes(StandardCharsets.UTF_8), props);

        // Attempt 1 -> 10s retry queue
        helper.handleFailure(msg, mockChannel, 1L, "r.10s", "r.30s", "dlq.key",
                new RuntimeException("Temporary DB glitch"));
        verify(mockRabbit).send(eq(""), eq("r.10s"), any(Message.class));
        verify(mockChannel).basicAck(1L, false);

        // Attempt 2 -> 30s retry queue
        props.setHeader(ConsumerRetryHelper.RETRY_COUNT_HEADER, 1);
        helper.handleFailure(msg, mockChannel, 2L, "r.10s", "r.30s", "dlq.key",
                new RuntimeException("Temporary DB glitch"));
        verify(mockRabbit).send(eq(""), eq("r.30s"), any(Message.class));
        verify(mockChannel).basicAck(2L, false);

        // Attempt 3 -> DLQ
        props.setHeader(ConsumerRetryHelper.RETRY_COUNT_HEADER, 2);
        helper.handleFailure(msg, mockChannel, 3L, "r.10s", "r.30s", "dlq.key",
                new RuntimeException("Still failing"));
        verify(mockRabbit).send(eq(RabbitMQConfig.REVIEW_DLX_EXCHANGE), eq("dlq.key"), any(Message.class));
        verify(mockChannel).basicAck(3L, false);

        // Non-retryable on first attempt -> direct DLQ
        MessageProperties freshProps = new MessageProperties();
        Message badMsg = new Message("{}".getBytes(StandardCharsets.UTF_8), freshProps);
        helper.handleFailure(badMsg, mockChannel, 4L, "r.10s", "r.30s", "dlq.key",
                new NonRetryableEventException("Invalid payload"));
        verify(mockRabbit, times(2)).send(eq(RabbitMQConfig.REVIEW_DLX_EXCHANGE), eq("dlq.key"), any(Message.class));
        verify(mockChannel).basicAck(4L, false);
    }
}
