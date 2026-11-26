package com.backend.review_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.backend.review_service.entity.OutboxEvent;
import com.backend.review_service.entity.Review;
import com.backend.review_service.enums.OutboxStatus;
import com.backend.review_service.enums.ReviewStatus;
import com.backend.review_service.exception.NonRetryableEventException;
import com.backend.review_service.messaging.SessionCompletedEvent;
import com.backend.review_service.repository.ConsumerInboxEventRepository;
import com.backend.review_service.repository.OutboxEventRepository;
import com.backend.review_service.repository.OutboxPublishAttemptRepository;
import com.backend.review_service.repository.ReviewEligibleSkillRepository;
import com.backend.review_service.repository.ReviewRepository;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest
class SessionCompletionServiceTest {

    @Autowired
    private SessionCompletionService sessionCompletionService;

    @Autowired
    private ReviewRepository reviewRepository;

    @Autowired
    private ReviewEligibleSkillRepository eligibleSkillRepository;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private OutboxPublishAttemptRepository attemptRepository;

    @Autowired
    private ConsumerInboxEventRepository inboxRepository;

    @BeforeEach
    void cleanDb() {
        eligibleSkillRepository.deleteAll();
        attemptRepository.deleteAll();
        outboxEventRepository.deleteAll();
        reviewRepository.deleteAll();
        inboxRepository.deleteAll();
    }

    @Test
    void createsTwoPendingReviewsEligibleSkillsAndOneExpiryOutboxIdempotently() {
        UUID exchangeId = UUID.randomUUID();
        UUID eventId1 = UUID.randomUUID();
        Instant completedAt = Instant.parse("2026-11-20T10:00:00Z");

        SessionCompletedEvent event = SessionCompletedEvent.builder()
                .eventId(eventId1)
                .exchangeId(exchangeId)
                .completedAt(completedAt)
                .participantIds(List.of(10L, 20L))
                .teachingResponsibilities(List.of(
                        SessionCompletedEvent.TeachingResponsibility.builder()
                                .teacherId(20L)
                                .skillIds(List.of(101L))
                                .build()))
                .build();

        sessionCompletionService.processSessionCompleted(event);

        List<Review> reviews = reviewRepository.findByExchangeId(exchangeId);
        assertThat(reviews).hasSize(2);
        assertThat(reviews).allSatisfy(r -> {
            assertThat(r.getStatus()).isEqualTo(ReviewStatus.PENDING);
            assertThat(r.getOverallRating()).isNull();
            assertThat(r.getDeadlineAt()).isEqualTo(completedAt.plus(5, ChronoUnit.DAYS));
        });

        Review reviewBy10 = reviewRepository.findByExchangeIdAndReviewerId(exchangeId, 10L).orElseThrow();
        Review reviewBy20 = reviewRepository.findByExchangeIdAndReviewerId(exchangeId, 20L).orElseThrow();
        assertThat(eligibleSkillRepository.existsByReview_ReviewIdAndSkillId(reviewBy10.getReviewId(), 101L)).isTrue();
        assertThat(eligibleSkillRepository.findByReview_ReviewId(reviewBy20.getReviewId())).isEmpty();

        List<OutboxEvent> outboxEvents = outboxEventRepository.findAll();
        assertThat(outboxEvents).hasSize(1);
        assertThat(outboxEvents.get(0).getStatus()).isEqualTo(OutboxStatus.PENDING);
        assertThat(outboxEvents.get(0).getAggregateId()).isEqualTo(exchangeId);

        // Replay exact same eventId -> no duplicates
        sessionCompletionService.processSessionCompleted(event);
        assertThat(reviewRepository.findByExchangeId(exchangeId)).hasSize(2);
        assertThat(outboxEventRepository.findAll()).hasSize(1);

        // Replay duplicate completion with a different eventId -> still no duplicate reviews or outbox
        event.setEventId(UUID.randomUUID());
        sessionCompletionService.processSessionCompleted(event);
        assertThat(reviewRepository.findByExchangeId(exchangeId)).hasSize(2);
        assertThat(outboxEventRepository.findAll()).hasSize(1);
    }

    @Test
    void rejectsSameParticipantWithNonRetryableException() {
        SessionCompletedEvent invalidEvent = SessionCompletedEvent.builder()
                .eventId(UUID.randomUUID())
                .exchangeId(UUID.randomUUID())
                .completedAt(Instant.now())
                .participantIds(List.of(10L, 10L))
                .build();

        assertThatThrownBy(() -> sessionCompletionService.processSessionCompleted(invalidEvent))
                .isInstanceOf(NonRetryableEventException.class);
    }
}
