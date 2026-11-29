package com.backend.review_service.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;

import com.backend.review_service.entity.OutboxEvent;
import com.backend.review_service.entity.OutboxPublishAttempt;
import com.backend.review_service.enums.OutboxStatus;
import com.backend.review_service.enums.PublishAttemptStatus;
import com.backend.review_service.repository.OutboxClaimRepository;
import com.backend.review_service.repository.OutboxEventRepository;
import com.backend.review_service.repository.OutboxPublishAttemptRepository;
import com.backend.review_service.service.OutboxStateService;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.MessagePostProcessor;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest
class OutboxPublisherExecutionTest {

    @Autowired
    private OutboxClaimRepository outboxClaimRepository;

    @Autowired
    private OutboxStateService outboxStateService;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private OutboxPublishAttemptRepository attemptRepository;

    @Autowired
    private JsonMapper jsonMapper;

    @BeforeEach
    void cleanDb() {
        attemptRepository.deleteAll();
        outboxEventRepository.deleteAll();
    }

    private UUID savePendingOutboxEvent() {
        UUID eventId = UUID.randomUUID();
        UUID exchangeId = UUID.randomUUID();
        ExpiryEventPayload payload = ExpiryEventPayload.builder()
                .eventId(eventId)
                .exchangeId(exchangeId)
                .deadlineAt(Instant.now().plus(5, ChronoUnit.DAYS))
                .build();
        outboxEventRepository.save(OutboxEvent.builder()
                .eventId(eventId)
                .aggregateType("EXCHANGE")
                .aggregateId(exchangeId)
                .eventType("REVIEW_EXPIRY_DUE")
                .payload(jsonMapper.writeValueAsString(payload))
                .status(OutboxStatus.PENDING)
                .attemptCount(0)
                .claimGeneration(0L)
                .build());
        return eventId;
    }

    private OutboxPublisher createPublisher(RabbitTemplate rabbitTemplate) {
        OutboxPublisher publisher = new OutboxPublisher(
                outboxClaimRepository, outboxStateService, rabbitTemplate, jsonMapper);
        ReflectionTestUtils.setField(publisher, "publisherEnabled", true);
        ReflectionTestUtils.setField(publisher, "publishTimeoutMs", 150L);
        return publisher;
    }

    @Test
    void sequentialBatchContinuesAfterNackAndMarksConfirmedEventPublished() {
        UUID failingEventId = savePendingOutboxEvent();
        UUID succeedingEventId = savePendingOutboxEvent();

        RabbitTemplate mockRabbit = mock(RabbitTemplate.class);
        doAnswer(invocation -> {
            ExpiryEventPayload payload = invocation.getArgument(2);
            CorrelationData cd = invocation.getArgument(4);
            if (payload.getEventId().equals(failingEventId)) {
                cd.getFuture().complete(new CorrelationData.Confirm(false, "Broker busy"));
            } else {
                cd.getFuture().complete(new CorrelationData.Confirm(true, null));
            }
            return null;
        }).when(mockRabbit).convertAndSend(
                anyString(), anyString(), any(Object.class), any(MessagePostProcessor.class), any(CorrelationData.class));

        OutboxPublisher publisher = createPublisher(mockRabbit);
        publisher.pollAndPublish();
        publisher.shutdown();

        OutboxEvent failedEvent = outboxEventRepository.findById(failingEventId).orElseThrow();
        assertThat(failedEvent.getStatus()).isEqualTo(OutboxStatus.PENDING);
        assertThat(failedEvent.getAttemptCount()).isEqualTo(1);
        assertThat(failedEvent.getFirstFailedAt()).isNotNull();
        assertThat(failedEvent.getNextAttemptAt()).isNotNull();

        List<OutboxPublishAttempt> failedAttempts = attemptRepository
                .findByOutboxEvent_EventIdOrderByAttemptNumberAsc(failingEventId);
        assertThat(failedAttempts).hasSize(1);
        assertThat(failedAttempts.get(0).getStatus()).isEqualTo(PublishAttemptStatus.FAILED);
        assertThat(failedAttempts.get(0).getErrorCode()).isEqualTo("BROKER_NACK");

        OutboxEvent confirmedEvent = outboxEventRepository.findById(succeedingEventId).orElseThrow();
        assertThat(confirmedEvent.getStatus()).isEqualTo(OutboxStatus.PUBLISHED);
        assertThat(confirmedEvent.getPublishedAt()).isNotNull();
        assertThat(confirmedEvent.getClaimedBy()).isNull();
    }

    @Test
    void publishTimeoutRecordsOutcomeUnknownAndLateAckReconcilesToPublished() {
        UUID eventId = savePendingOutboxEvent();
        AtomicReference<CorrelationData> capturedCorrelation = new AtomicReference<>();

        RabbitTemplate mockRabbit = mock(RabbitTemplate.class);
        doAnswer(invocation -> {
            capturedCorrelation.set(invocation.getArgument(4));
            return null; // Never complete before 150ms timeout
        }).when(mockRabbit).convertAndSend(
                anyString(), anyString(), any(Object.class), any(MessagePostProcessor.class), any(CorrelationData.class));

        OutboxPublisher publisher = createPublisher(mockRabbit);
        publisher.pollAndPublish();

        OutboxEvent afterTimeout = outboxEventRepository.findById(eventId).orElseThrow();
        assertThat(afterTimeout.getStatus()).isEqualTo(OutboxStatus.PENDING);
        assertThat(afterTimeout.getAttemptCount()).isEqualTo(1);

        List<OutboxPublishAttempt> attempts = attemptRepository
                .findByOutboxEvent_EventIdOrderByAttemptNumberAsc(eventId);
        assertThat(attempts).hasSize(1);
        assertThat(attempts.get(0).getStatus()).isEqualTo(PublishAttemptStatus.OUTCOME_UNKNOWN);
        assertThat(attempts.get(0).getErrorCode()).isEqualTo("PUBLISH_TIMEOUT");

        // Late positive broker confirm arrives -> reconciles attempt and outbox event
        capturedCorrelation.get().getFuture().complete(new CorrelationData.Confirm(true, null));

        OutboxEvent afterLateConfirm = outboxEventRepository.findById(eventId).orElseThrow();
        assertThat(afterLateConfirm.getStatus()).isEqualTo(OutboxStatus.PUBLISHED);
        assertThat(attemptRepository.findById(attempts.get(0).getAttemptId()).orElseThrow().getStatus())
                .isEqualTo(PublishAttemptStatus.CONFIRMED);
        publisher.shutdown();
    }
}
