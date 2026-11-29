package com.backend.review_service.service;

import com.backend.review_service.dto.ModerationRequest;
import com.backend.review_service.dto.ReviewResponseDto;
import com.backend.review_service.entity.Review;
import com.backend.review_service.entity.ReviewModerationAudit;
import com.backend.review_service.enums.ModerationAction;
import com.backend.review_service.enums.ReviewStatus;
import com.backend.review_service.exception.InvalidReviewStateException;
import com.backend.review_service.exception.ResourceNotFoundException;
import com.backend.review_service.repository.ReviewModerationAuditRepository;
import com.backend.review_service.repository.ReviewRepository;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Handles moderator hide, restore, and terminal remove transitions with audit logging and aggregate updates.
 */
@Service
@RequiredArgsConstructor
public class ModerationService {

    private final ReviewRepository reviewRepository;
    private final ReviewModerationAuditRepository auditRepository;
    private final RatingAggregateService ratingAggregateService;
    private final ReviewService reviewService;

    @Transactional
    public ReviewResponseDto hideReview(UUID reviewId, Long moderatorId, ModerationRequest request) {
        Review review = reviewRepository.findByIdForUpdate(reviewId)
                .orElseThrow(() -> new ResourceNotFoundException("Review not found: " + reviewId));
        if (review.getStatus() != ReviewStatus.PUBLISHED) {
            throw new InvalidReviewStateException("Only PUBLISHED reviews can be hidden");
        }

        review.setStatus(ReviewStatus.HIDDEN);
        reviewRepository.save(review);
        ratingAggregateService.removePublishedReview(review);
        saveAudit(review, moderatorId, ModerationAction.HIDE, request.getReason());
        return reviewService.getReviewDetails(reviewId, moderatorId, true);
    }

    @Transactional
    public ReviewResponseDto restoreReview(UUID reviewId, Long moderatorId, ModerationRequest request) {
        Review review = reviewRepository.findByIdForUpdate(reviewId)
                .orElseThrow(() -> new ResourceNotFoundException("Review not found: " + reviewId));
        if (review.getStatus() != ReviewStatus.HIDDEN) {
            throw new InvalidReviewStateException("Only HIDDEN reviews can be restored");
        }

        review.setStatus(ReviewStatus.PUBLISHED);
        reviewRepository.save(review);
        ratingAggregateService.applyPublishedReview(review);
        saveAudit(review, moderatorId, ModerationAction.RESTORE, request.getReason());
        return reviewService.getReviewDetails(reviewId, moderatorId, true);
    }

    @Transactional
    public ReviewResponseDto removeReview(UUID reviewId, Long moderatorId, ModerationRequest request) {
        Review review = reviewRepository.findByIdForUpdate(reviewId)
                .orElseThrow(() -> new ResourceNotFoundException("Review not found: " + reviewId));
        ReviewStatus previousStatus = review.getStatus();
        if (previousStatus != ReviewStatus.PUBLISHED && previousStatus != ReviewStatus.HIDDEN) {
            throw new InvalidReviewStateException(
                    "Only PUBLISHED or HIDDEN reviews can be removed (current status: " + previousStatus + ")");
        }

        review.setStatus(ReviewStatus.REMOVED);
        reviewRepository.save(review);
        // Only subtract aggregates if the review was currently PUBLISHED (HIDDEN already subtracted it).
        if (previousStatus == ReviewStatus.PUBLISHED) {
            ratingAggregateService.removePublishedReview(review);
        }
        saveAudit(review, moderatorId, ModerationAction.REMOVE, request.getReason());
        return reviewService.getReviewDetails(reviewId, moderatorId, true);
    }

    private void saveAudit(Review review, Long moderatorId, ModerationAction action, String reason) {
        auditRepository.save(ReviewModerationAudit.builder()
                .review(review)
                .moderatorId(moderatorId)
                .action(action)
                .reason(reason.trim())
                .build());
    }
}
