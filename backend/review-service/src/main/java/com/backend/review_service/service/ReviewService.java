package com.backend.review_service.service;

import com.backend.review_service.dto.PublicReviewDto;
import com.backend.review_service.dto.ReviewResponseDto;
import com.backend.review_service.dto.SkillRatingAggregateDto;
import com.backend.review_service.dto.SkillRatingDto;
import com.backend.review_service.dto.SubmitReviewRequest;
import com.backend.review_service.dto.UpdateReviewDraftRequest;
import com.backend.review_service.dto.UserRatingAggregateDto;
import com.backend.review_service.entity.Review;
import com.backend.review_service.entity.ReviewEligibleSkill;
import com.backend.review_service.entity.SkillRating;
import com.backend.review_service.entity.SkillRatingAggregate;
import com.backend.review_service.entity.UserRatingAggregate;
import com.backend.review_service.enums.ReviewStatus;
import com.backend.review_service.exception.ForbiddenActionException;
import com.backend.review_service.exception.InvalidReviewStateException;
import com.backend.review_service.exception.ResourceNotFoundException;
import com.backend.review_service.repository.ReviewEligibleSkillRepository;
import com.backend.review_service.repository.ReviewRepository;
import com.backend.review_service.repository.SkillRatingAggregateRepository;
import com.backend.review_service.repository.SkillRatingRepository;
import com.backend.review_service.repository.UserRatingAggregateRepository;
import java.time.Instant;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Core business service for review retrieval, draft editing, submission, blind publication, and public queries.
 */
@Service
@RequiredArgsConstructor
public class ReviewService {

    private static final int MAX_FEEDBACK_LENGTH = 1000;
    private static final Pattern HTML_TAG_PATTERN = Pattern.compile("<\\s*/?\\s*[a-zA-Z][^>]*>");

    private final ReviewRepository reviewRepository;
    private final ReviewEligibleSkillRepository eligibleSkillRepository;
    private final SkillRatingRepository skillRatingRepository;
    private final UserRatingAggregateRepository userAggregateRepository;
    private final SkillRatingAggregateRepository skillAggregateRepository;
    private final RatingAggregateService ratingAggregateService;

    @Transactional(readOnly = true)
    public Page<ReviewResponseDto> getMyPendingReviews(Long currentUserId, Pageable pageable) {
        Page<Review> page = reviewRepository.findByReviewerIdAndStatusOrderByDeadlineAtAsc(
                currentUserId, ReviewStatus.PENDING, pageable);
        return mapToResponsePage(page);
    }

    @Transactional(readOnly = true)
    public ReviewResponseDto getReviewDetails(UUID reviewId, Long currentUserId, boolean isModerator) {
        Review review = reviewRepository.findById(reviewId)
                .orElseThrow(() -> new ResourceNotFoundException("Review not found: " + reviewId));

        boolean isOwner = review.getReviewerId().equals(currentUserId);
        boolean isPublished = review.getStatus() == ReviewStatus.PUBLISHED;
        if (!isOwner && !isPublished && !isModerator) {
            throw new ForbiddenActionException("You are not authorized to view this review");
        }

        List<Long> eligibleSkills = eligibleSkillRepository.findByReview_ReviewId(reviewId).stream()
                .map(ReviewEligibleSkill::getSkillId)
                .toList();
        List<SkillRatingDto> skillRatings = skillRatingRepository.findByReview_ReviewId(reviewId).stream()
                .map(sr -> new SkillRatingDto(sr.getSkillId(), sr.getRating()))
                .toList();
        return toResponseDto(review, eligibleSkills, skillRatings);
    }

    @Transactional
    public ReviewResponseDto updateDraft(UUID reviewId, Long currentUserId, UpdateReviewDraftRequest request) {
        Review review = reviewRepository.findByIdForUpdate(reviewId)
                .orElseThrow(() -> new ResourceNotFoundException("Review not found: " + reviewId));

        if (!review.getReviewerId().equals(currentUserId)) {
            throw new ForbiddenActionException("You can only edit your own reviews");
        }
        if (review.getStatus() != ReviewStatus.PENDING && review.getStatus() != ReviewStatus.SUBMITTED) {
            throw new InvalidReviewStateException(
                    "Only PENDING or unpublished SUBMITTED reviews can be edited (current status: "
                            + review.getStatus() + ")");
        }

        Instant now = reviewRepository.currentDatabaseTimestamp();
        if (!now.isBefore(review.getDeadlineAt())) {
            throw new InvalidReviewStateException("Review editing deadline has passed");
        }

        if (request.getOverallRating() != null) {
            review.setOverallRating(request.getOverallRating());
        }
        if (request.getFeedback() != null) {
            review.setFeedback(sanitizeAndValidateFeedback(request.getFeedback()));
        }
        if (request.getSkillRatings() != null) {
            replaceSkillRatings(review, request.getSkillRatings());
        }

        Review saved = reviewRepository.save(review);
        return buildDetailedDto(saved);
    }

    @Transactional
    public ReviewResponseDto submitReview(UUID reviewId, Long currentUserId, SubmitReviewRequest request) {
        Review lookup = reviewRepository.findById(reviewId)
                .orElseThrow(() -> new ResourceNotFoundException("Review not found: " + reviewId));

        if (!lookup.getReviewerId().equals(currentUserId)) {
            throw new ForbiddenActionException("You can only submit your own reviews");
        }

        // Lock both participant reviews in deterministic order to prevent blind-publish race conditions.
        List<Review> exchangeReviews = reviewRepository.findByExchangeIdForUpdate(lookup.getExchangeId());
        Review target = exchangeReviews.stream()
                .filter(r -> r.getReviewId().equals(reviewId))
                .findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Review not found: " + reviewId));

        if (target.getStatus() != ReviewStatus.PENDING && target.getStatus() != ReviewStatus.SUBMITTED) {
            throw new InvalidReviewStateException(
                    "Review cannot be submitted in status: " + target.getStatus());
        }

        Instant now = reviewRepository.currentDatabaseTimestamp();
        if (!now.isBefore(target.getDeadlineAt())) {
            throw new InvalidReviewStateException("Review submission deadline has passed");
        }

        target.setOverallRating(request.getOverallRating());
        target.setFeedback(sanitizeAndValidateFeedback(request.getFeedback()));
        if (target.getSubmittedAt() == null) {
            target.setSubmittedAt(now);
        }
        target.setStatus(ReviewStatus.SUBMITTED);

        replaceSkillRatings(target, request.getSkillRatings());
        reviewRepository.save(target);

        boolean allSubmitted = exchangeReviews.size() == 2
                && exchangeReviews.stream().allMatch(r -> r.getStatus() == ReviewStatus.SUBMITTED);
        if (allSubmitted) {
            for (Review participantReview : exchangeReviews) {
                participantReview.setStatus(ReviewStatus.PUBLISHED);
                participantReview.setPublishedAt(now);
                reviewRepository.save(participantReview);
                ratingAggregateService.applyPublishedReview(participantReview);
            }
        }

        return buildDetailedDto(target);
    }

    @Transactional(readOnly = true)
    public Page<PublicReviewDto> getPublicUserReviews(Long userId, Pageable pageable) {
        Page<Review> page = reviewRepository.findByRevieweeIdAndStatusOrderByPublishedAtDesc(
                userId, ReviewStatus.PUBLISHED, pageable);
        List<UUID> reviewIds = page.getContent().stream().map(Review::getReviewId).toList();
        Map<UUID, List<SkillRatingDto>> skillRatingsByReview = reviewIds.isEmpty()
                ? Collections.emptyMap()
                : skillRatingRepository.findByReview_ReviewIdIn(reviewIds).stream()
                        .collect(Collectors.groupingBy(
                                sr -> sr.getReview().getReviewId(),
                                Collectors.mapping(
                                        sr -> new SkillRatingDto(sr.getSkillId(), sr.getRating()),
                                        Collectors.toList())));

        return page.map(r -> PublicReviewDto.builder()
                .reviewId(r.getReviewId())
                .exchangeId(r.getExchangeId())
                .reviewerId(r.getReviewerId())
                .revieweeId(r.getRevieweeId())
                .overallRating(r.getOverallRating())
                .feedback(r.getFeedback())
                .publishedAt(r.getPublishedAt())
                .skillRatings(skillRatingsByReview.getOrDefault(r.getReviewId(), List.of()))
                .build());
    }

    @Transactional(readOnly = true)
    public UserRatingAggregateDto getUserRatingAggregate(Long userId) {
        UserRatingAggregate agg = userAggregateRepository.findById(userId).orElse(null);
        if (agg == null) {
            return UserRatingAggregateDto.builder()
                    .userId(userId)
                    .totalReviews(0L)
                    .ratingSum(0L)
                    .averageRating(null)
                    .updatedAt(null)
                    .build();
        }
        return UserRatingAggregateDto.builder()
                .userId(agg.getUserId())
                .totalReviews(agg.getTotalReviews())
                .ratingSum(agg.getRatingSum())
                .averageRating(agg.getAverageRating())
                .updatedAt(agg.getUpdatedAt())
                .build();
    }

    @Transactional(readOnly = true)
    public SkillRatingAggregateDto getSkillRatingAggregate(Long skillId) {
        SkillRatingAggregate agg = skillAggregateRepository.findById(skillId).orElse(null);
        if (agg == null) {
            return SkillRatingAggregateDto.builder()
                    .skillId(skillId)
                    .totalRatings(0L)
                    .ratingSum(0L)
                    .averageRating(null)
                    .updatedAt(null)
                    .build();
        }
        return SkillRatingAggregateDto.builder()
                .skillId(agg.getSkillId())
                .totalRatings(agg.getTotalRatings())
                .ratingSum(agg.getRatingSum())
                .averageRating(agg.getAverageRating())
                .updatedAt(agg.getUpdatedAt())
                .build();
    }

    private String sanitizeAndValidateFeedback(String rawFeedback) {
        if (rawFeedback == null) {
            return null;
        }
        String trimmed = rawFeedback.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > MAX_FEEDBACK_LENGTH) {
            throw new IllegalArgumentException("Feedback must not exceed " + MAX_FEEDBACK_LENGTH + " characters");
        }
        if (HTML_TAG_PATTERN.matcher(trimmed).find()) {
            throw new IllegalArgumentException("Feedback must be plain text and must not contain HTML");
        }
        return trimmed;
    }

    private void replaceSkillRatings(Review review, List<SkillRatingDto> requestedRatings) {
        skillRatingRepository.deleteByReview_ReviewId(review.getReviewId());
        skillRatingRepository.flush();

        if (requestedRatings == null || requestedRatings.isEmpty()) {
            return;
        }

        Set<Long> eligibleSkillIds = eligibleSkillRepository.findByReview_ReviewId(review.getReviewId()).stream()
                .map(ReviewEligibleSkill::getSkillId)
                .collect(Collectors.toSet());

        Set<Long> seenSkillIds = new HashSet<>();
        for (SkillRatingDto item : requestedRatings) {
            if (!seenSkillIds.add(item.getSkillId())) {
                throw new IllegalArgumentException("Duplicate skillId in skillRatings: " + item.getSkillId());
            }
            if (!eligibleSkillIds.contains(item.getSkillId())) {
                throw new IllegalArgumentException(
                        "Skill " + item.getSkillId() + " was not taught by the reviewee in this exchange");
            }
            skillRatingRepository.save(SkillRating.builder()
                    .review(review)
                    .skillId(item.getSkillId())
                    .rating(item.getRating())
                    .build());
        }
    }

    private Page<ReviewResponseDto> mapToResponsePage(Page<Review> page) {
        List<UUID> reviewIds = page.getContent().stream().map(Review::getReviewId).toList();
        if (reviewIds.isEmpty()) {
            return page.map(r -> toResponseDto(r, List.of(), List.of()));
        }

        Map<UUID, List<Long>> eligibleByReview = eligibleSkillRepository.findByReview_ReviewIdIn(reviewIds).stream()
                .collect(Collectors.groupingBy(
                        e -> e.getReview().getReviewId(),
                        Collectors.mapping(ReviewEligibleSkill::getSkillId, Collectors.toList())));
        Map<UUID, List<SkillRatingDto>> ratingsByReview = skillRatingRepository.findByReview_ReviewIdIn(reviewIds).stream()
                .collect(Collectors.groupingBy(
                        sr -> sr.getReview().getReviewId(),
                        Collectors.mapping(
                                sr -> new SkillRatingDto(sr.getSkillId(), sr.getRating()),
                                Collectors.toList())));

        return page.map(r -> toResponseDto(
                r,
                eligibleByReview.getOrDefault(r.getReviewId(), List.of()),
                ratingsByReview.getOrDefault(r.getReviewId(), List.of())));
    }

    private ReviewResponseDto buildDetailedDto(Review review) {
        List<Long> eligibleSkills = eligibleSkillRepository.findByReview_ReviewId(review.getReviewId()).stream()
                .map(ReviewEligibleSkill::getSkillId)
                .toList();
        List<SkillRatingDto> skillRatings = skillRatingRepository.findByReview_ReviewId(review.getReviewId()).stream()
                .map(sr -> new SkillRatingDto(sr.getSkillId(), sr.getRating()))
                .toList();
        return toResponseDto(review, eligibleSkills, skillRatings);
    }

    private ReviewResponseDto toResponseDto(
            Review review,
            List<Long> eligibleSkillIds,
            List<SkillRatingDto> skillRatings) {
        return ReviewResponseDto.builder()
                .reviewId(review.getReviewId())
                .exchangeId(review.getExchangeId())
                .reviewerId(review.getReviewerId())
                .revieweeId(review.getRevieweeId())
                .overallRating(review.getOverallRating())
                .feedback(review.getFeedback())
                .status(review.getStatus())
                .createdAt(review.getCreatedAt())
                .submittedAt(review.getSubmittedAt())
                .publishedAt(review.getPublishedAt())
                .updatedAt(review.getUpdatedAt())
                .deadlineAt(review.getDeadlineAt())
                .eligibleSkillIds(eligibleSkillIds)
                .skillRatings(skillRatings)
                .build();
    }
}
