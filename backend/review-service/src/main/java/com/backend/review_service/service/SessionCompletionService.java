package com.backend.review_service.service;

import com.backend.review_service.entity.ConsumerInboxEvent;
import com.backend.review_service.entity.OutboxEvent;
import com.backend.review_service.entity.Review;
import com.backend.review_service.entity.ReviewEligibleSkill;
import com.backend.review_service.enums.OutboxStatus;
import com.backend.review_service.enums.ReviewStatus;
import com.backend.review_service.exception.NonRetryableEventException;
import com.backend.review_service.messaging.ExpiryEventPayload;
import com.backend.review_service.messaging.SessionCompletedEvent;
import com.backend.review_service.repository.ConsumerInboxEventRepository;
import com.backend.review_service.repository.OutboxEventRepository;
import com.backend.review_service.repository.ReviewEligibleSkillRepository;
import com.backend.review_service.repository.ReviewRepository;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Idempotently creates the two participant reviews, eligible skill snapshots, and expiry outbox event.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SessionCompletionService {

    public static final String AGGREGATE_TYPE_EXCHANGE = "EXCHANGE";
    public static final String EVENT_TYPE_SESSION_COMPLETED = "SESSION_COMPLETED";
    public static final String EVENT_TYPE_REVIEW_EXPIRY_DUE = "REVIEW_EXPIRY_DUE";
    public static final long REVIEW_DEADLINE_DAYS = 5L;

    private final ConsumerInboxEventRepository inboxRepository;
    private final ReviewRepository reviewRepository;
    private final ReviewEligibleSkillRepository eligibleSkillRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final JsonMapper jsonMapper;

    @Transactional
    public void processSessionCompleted(SessionCompletedEvent event) {
        validateEvent(event);

        if (inboxRepository.existsByEventId(event.getEventId())) {
            log.info("Skipping already processed SessionCompletedEvent eventId={}", event.getEventId());
            return;
        }

        UUID exchangeId = event.getExchangeId();
        Long userA = event.getParticipantIds().get(0);
        Long userB = event.getParticipantIds().get(1);

        // Guard against duplicate completion events that carry a new eventId for the same exchange.
        List<Review> existingReviews = reviewRepository.findByExchangeId(exchangeId);
        if (existingReviews.isEmpty()) {
            Instant deadlineAt = event.getCompletedAt().plus(REVIEW_DEADLINE_DAYS, ChronoUnit.DAYS);
            Map<Long, Set<Long>> skillsByTeacher = indexSkillsByTeacher(event);

            Review reviewA = createPendingReview(userA, userB, exchangeId, deadlineAt);
            Review reviewB = createPendingReview(userB, userA, exchangeId, deadlineAt);

            saveEligibleSkills(reviewA, skillsByTeacher.getOrDefault(userB, Set.of()));
            saveEligibleSkills(reviewB, skillsByTeacher.getOrDefault(userA, Set.of()));

            createExpiryOutboxIfAbsent(exchangeId, deadlineAt);
            log.info("Created 2 PENDING reviews and expiry outbox for exchangeId={} deadlineAt={}",
                    exchangeId, deadlineAt);
        } else {
            log.info("Reviews already exist for exchangeId={}; recording inbox eventId={} only",
                    exchangeId, event.getEventId());
        }

        inboxRepository.save(ConsumerInboxEvent.builder()
                .eventId(event.getEventId())
                .eventType(EVENT_TYPE_SESSION_COMPLETED)
                .processedAt(Instant.now())
                .build());
    }

    private void validateEvent(SessionCompletedEvent event) {
        if (event == null) {
            throw new NonRetryableEventException("SessionCompletedEvent payload is null");
        }
        if (event.getEventId() == null) {
            throw new NonRetryableEventException("SessionCompletedEvent.eventId is required");
        }
        if (event.getExchangeId() == null) {
            throw new NonRetryableEventException("SessionCompletedEvent.exchangeId is required");
        }
        if (event.getCompletedAt() == null) {
            throw new NonRetryableEventException("SessionCompletedEvent.completedAt is required");
        }
        List<Long> participants = event.getParticipantIds();
        if (participants == null || participants.size() != 2) {
            throw new NonRetryableEventException("SessionCompletedEvent.participantIds must contain exactly 2 users");
        }
        Long first = participants.get(0);
        Long second = participants.get(1);
        if (first == null || second == null || first <= 0 || second <= 0 || first.equals(second)) {
            throw new NonRetryableEventException("SessionCompletedEvent.participantIds must be 2 distinct positive IDs");
        }
        if (event.getTeachingResponsibilities() != null) {
            Set<Long> participantSet = Set.of(first, second);
            for (SessionCompletedEvent.TeachingResponsibility resp : event.getTeachingResponsibilities()) {
                if (resp == null || resp.getTeacherId() == null || !participantSet.contains(resp.getTeacherId())) {
                    throw new NonRetryableEventException("TeachingResponsibility references an unknown teacherId");
                }
            }
        }
    }

    private Map<Long, Set<Long>> indexSkillsByTeacher(SessionCompletedEvent event) {
        Map<Long, Set<Long>> result = new HashMap<>();
        if (event.getTeachingResponsibilities() == null) {
            return result;
        }
        for (SessionCompletedEvent.TeachingResponsibility resp : event.getTeachingResponsibilities()) {
            if (resp.getSkillIds() == null) {
                continue;
            }
            Set<Long> target = result.computeIfAbsent(resp.getTeacherId(), ignored -> new LinkedHashSet<>());
            for (Long skillId : resp.getSkillIds()) {
                if (skillId != null && skillId > 0) {
                    target.add(skillId);
                }
            }
        }
        return result;
    }

    private Review createPendingReview(Long reviewerId, Long revieweeId, UUID exchangeId, Instant deadlineAt) {
        return reviewRepository.save(Review.builder()
                .reviewerId(reviewerId)
                .revieweeId(revieweeId)
                .exchangeId(exchangeId)
                .status(ReviewStatus.PENDING)
                .deadlineAt(deadlineAt)
                .build());
    }

    private void saveEligibleSkills(Review review, Set<Long> skillIds) {
        for (Long skillId : skillIds) {
            eligibleSkillRepository.save(ReviewEligibleSkill.builder()
                    .review(review)
                    .skillId(skillId)
                    .build());
        }
    }

    private void createExpiryOutboxIfAbsent(UUID exchangeId, Instant deadlineAt) {
        boolean alreadyExists = outboxEventRepository
                .findByAggregateTypeAndAggregateIdAndEventType(
                        AGGREGATE_TYPE_EXCHANGE, exchangeId, EVENT_TYPE_REVIEW_EXPIRY_DUE)
                .isPresent();
        if (alreadyExists) {
            return;
        }

        UUID outboxEventId = UUID.randomUUID();
        ExpiryEventPayload payload = ExpiryEventPayload.builder()
                .eventId(outboxEventId)
                .exchangeId(exchangeId)
                .deadlineAt(deadlineAt)
                .build();

        String payloadJson = jsonMapper.writeValueAsString(payload);
        outboxEventRepository.save(OutboxEvent.builder()
                .eventId(outboxEventId)
                .aggregateType(AGGREGATE_TYPE_EXCHANGE)
                .aggregateId(exchangeId)
                .eventType(EVENT_TYPE_REVIEW_EXPIRY_DUE)
                .payload(payloadJson)
                .status(OutboxStatus.PENDING)
                .attemptCount(0)
                .claimGeneration(0L)
                .build());
    }
}
