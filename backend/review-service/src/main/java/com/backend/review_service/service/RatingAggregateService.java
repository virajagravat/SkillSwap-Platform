package com.backend.review_service.service;

import com.backend.review_service.entity.Review;
import com.backend.review_service.entity.SkillRating;
import com.backend.review_service.entity.SkillRatingAggregate;
import com.backend.review_service.entity.UserRatingAggregate;
import com.backend.review_service.repository.SkillRatingAggregateRepository;
import com.backend.review_service.repository.SkillRatingRepository;
import com.backend.review_service.repository.UserRatingAggregateRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Maintains user_rating_aggregate and skill_rating_aggregate within the caller's transaction.
 */
@Service
@RequiredArgsConstructor
public class RatingAggregateService {

    private final UserRatingAggregateRepository userAggregateRepository;
    private final SkillRatingAggregateRepository skillAggregateRepository;
    private final SkillRatingRepository skillRatingRepository;

    @Transactional(propagation = Propagation.MANDATORY)
    public void applyPublishedReview(Review review) {
        updateForReview(review, 1);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void removePublishedReview(Review review) {
        updateForReview(review, -1);
    }

    private void updateForReview(Review review, int direction) {
        if (review.getOverallRating() == null) {
            return;
        }
        Instant now = Instant.now();
        updateUserAggregate(review.getRevieweeId(), review.getOverallRating(), direction, now);

        List<SkillRating> skillRatings = skillRatingRepository.findByReview_ReviewId(review.getReviewId());
        for (SkillRating sr : skillRatings) {
            updateSkillAggregate(sr.getSkillId(), sr.getRating(), direction, now);
        }
    }

    private void updateUserAggregate(Long userId, int rating, int direction, Instant now) {
        UserRatingAggregate agg = findOrCreateUserAggregateForUpdate(userId, now);
        long nextTotal = Math.max(0L, agg.getTotalReviews() + direction);
        long nextSum = nextTotal == 0L ? 0L : Math.max(0L, agg.getRatingSum() + (long) direction * rating);
        agg.setTotalReviews(nextTotal);
        agg.setRatingSum(nextSum);
        agg.setAverageRating(computeAverage(nextSum, nextTotal));
        agg.setUpdatedAt(now);
        userAggregateRepository.save(agg);
    }

    private void updateSkillAggregate(Long skillId, int rating, int direction, Instant now) {
        SkillRatingAggregate agg = findOrCreateSkillAggregateForUpdate(skillId, now);
        long nextTotal = Math.max(0L, agg.getTotalRatings() + direction);
        long nextSum = nextTotal == 0L ? 0L : Math.max(0L, agg.getRatingSum() + (long) direction * rating);
        agg.setTotalRatings(nextTotal);
        agg.setRatingSum(nextSum);
        agg.setAverageRating(computeAverage(nextSum, nextTotal));
        agg.setUpdatedAt(now);
        skillAggregateRepository.save(agg);
    }

    private UserRatingAggregate findOrCreateUserAggregateForUpdate(Long userId, Instant now) {
        return userAggregateRepository.findByIdForUpdate(userId).orElseGet(() -> {
            try {
                userAggregateRepository.saveAndFlush(UserRatingAggregate.builder()
                        .userId(userId)
                        .totalReviews(0L)
                        .ratingSum(0L)
                        .averageRating(null)
                        .updatedAt(now)
                        .build());
            } catch (DataIntegrityViolationException ignored) {
                // Another concurrent transaction created the row first; lock it below.
            }
            return userAggregateRepository.findByIdForUpdate(userId).orElseThrow();
        });
    }

    private SkillRatingAggregate findOrCreateSkillAggregateForUpdate(Long skillId, Instant now) {
        return skillAggregateRepository.findByIdForUpdate(skillId).orElseGet(() -> {
            try {
                skillAggregateRepository.saveAndFlush(SkillRatingAggregate.builder()
                        .skillId(skillId)
                        .totalRatings(0L)
                        .ratingSum(0L)
                        .averageRating(null)
                        .updatedAt(now)
                        .build());
            } catch (DataIntegrityViolationException ignored) {
                // Another concurrent transaction created the row first; lock it below.
            }
            return skillAggregateRepository.findByIdForUpdate(skillId).orElseThrow();
        });
    }

    private BigDecimal computeAverage(long sum, long count) {
        if (count <= 0L) {
            return null;
        }
        return BigDecimal.valueOf(sum).divide(BigDecimal.valueOf(count), 2, RoundingMode.HALF_UP);
    }
}
