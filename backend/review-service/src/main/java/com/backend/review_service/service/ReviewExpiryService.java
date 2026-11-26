package com.backend.review_service.service;

import com.backend.review_service.entity.ConsumerInboxEvent;
import com.backend.review_service.entity.Review;
import com.backend.review_service.enums.ReviewStatus;
import com.backend.review_service.exception.NonRetryableEventException;
import com.backend.review_service.messaging.ExpiryEventPayload;
import com.backend.review_service.repository.ConsumerInboxEventRepository;
import com.backend.review_service.repository.ReviewRepository;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Shared expiry processor reused by both the RabbitMQ expiry consumer and the 1-minute recovery scheduler.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReviewExpiryService {

    public static final String EVENT_TYPE_REVIEW_EXPIRY_DUE = "REVIEW_EXPIRY_DUE";

    private final ReviewRepository reviewRepository;
    private final ConsumerInboxEventRepository inboxRepository;
    private final RatingAggregateService ratingAggregateService;

    /**
     * Processes a RabbitMQ expiry event.
     *
     * @return {@code true} if processed or already handled idempotently; {@code false} if delivered early.
     */
    @Transactional
    public boolean processExpiryEvent(ExpiryEventPayload payload) {
        if (payload == null || payload.getEventId() == null || payload.getExchangeId() == null) {
            throw new NonRetryableEventException("ExpiryEventPayload must include eventId and exchangeId");
        }
        if (inboxRepository.existsByEventId(payload.getEventId())) {
            log.info("Skipping already processed ExpiryEvent eventId={}", payload.getEventId());
            return true;
        }

        Instant dbNow = reviewRepository.currentDatabaseTimestamp();
        List<Review> reviews = reviewRepository.findByExchangeIdForUpdate(payload.getExchangeId());
        if (reviews.isEmpty()) {
            recordInbox(payload.getEventId(), dbNow);
            return true;
        }

        Instant effectiveDeadline = reviews.get(0).getDeadlineAt();
        if (dbNow.isBefore(effectiveDeadline)) {
            log.warn("Early expiry event ignored for exchangeId={} dbNow={} deadlineAt={}",
                    payload.getExchangeId(), dbNow, effectiveDeadline);
            return false;
        }

        applyExpiryRules(reviews, dbNow);
        recordInbox(payload.getEventId(), dbNow);
        return true;
    }

    @Transactional
    public void processOverdueExchange(UUID exchangeId) {
        Instant dbNow = reviewRepository.currentDatabaseTimestamp();
        List<Review> reviews = reviewRepository.findByExchangeIdForUpdate(exchangeId);
        if (reviews.isEmpty()) {
            return;
        }
        Instant effectiveDeadline = reviews.get(0).getDeadlineAt();
        if (dbNow.isBefore(effectiveDeadline)) {
            return;
        }
        applyExpiryRules(reviews, dbNow);
    }

    private void applyExpiryRules(List<Review> reviews, Instant now) {
        for (Review review : reviews) {
            if (review.getStatus() == ReviewStatus.SUBMITTED) {
                review.setStatus(ReviewStatus.PUBLISHED);
                review.setPublishedAt(now);
                reviewRepository.save(review);
                ratingAggregateService.applyPublishedReview(review);
            } else if (review.getStatus() == ReviewStatus.PENDING) {
                review.setStatus(ReviewStatus.EXPIRED);
                reviewRepository.save(review);
            }
        }
    }

    private void recordInbox(UUID eventId, Instant processedAt) {
        inboxRepository.save(ConsumerInboxEvent.builder()
                .eventId(eventId)
                .eventType(EVENT_TYPE_REVIEW_EXPIRY_DUE)
                .processedAt(processedAt)
                .build());
    }
}
