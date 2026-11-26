package com.backend.review_service.controller;

import com.backend.review_service.dto.PublicReviewDto;
import com.backend.review_service.dto.ReviewResponseDto;
import com.backend.review_service.dto.SkillRatingAggregateDto;
import com.backend.review_service.dto.SubmitReviewRequest;
import com.backend.review_service.dto.UpdateReviewDraftRequest;
import com.backend.review_service.dto.UserRatingAggregateDto;
import com.backend.review_service.security.AuthenticatedUserResolver;
import com.backend.review_service.service.ReviewService;
import jakarta.validation.Valid;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST endpoints for participant reviews and public user/skill rating summaries.
 */
@RestController
@RequiredArgsConstructor
public class ReviewController {

    private final ReviewService reviewService;
    private final AuthenticatedUserResolver userResolver;

    @GetMapping("/api/reviews/me/pending")
    public ResponseEntity<Page<ReviewResponseDto>> getMyPendingReviews(
            Authentication authentication,
            @PageableDefault(size = 20) Pageable pageable) {
        Long userId = userResolver.requireUserId(authentication);
        return ResponseEntity.ok(reviewService.getMyPendingReviews(userId, pageable));
    }

    @GetMapping("/api/reviews/{reviewId}")
    public ResponseEntity<ReviewResponseDto> getReviewDetails(
            @PathVariable UUID reviewId,
            Authentication authentication) {
        Long userId = userResolver.requireUserId(authentication);
        boolean isModerator = authentication.getAuthorities().stream()
                .anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()) || "ROLE_MODERATOR".equals(a.getAuthority()));
        return ResponseEntity.ok(reviewService.getReviewDetails(reviewId, userId, isModerator));
    }

    @PostMapping("/api/reviews/{reviewId}/submit")
    public ResponseEntity<ReviewResponseDto> submitReview(
            @PathVariable UUID reviewId,
            @Valid @RequestBody SubmitReviewRequest request,
            Authentication authentication) {
        Long userId = userResolver.requireUserId(authentication);
        return ResponseEntity.ok(reviewService.submitReview(reviewId, userId, request));
    }

    @PatchMapping("/api/reviews/{reviewId}")
    public ResponseEntity<ReviewResponseDto> updateDraft(
            @PathVariable UUID reviewId,
            @Valid @RequestBody UpdateReviewDraftRequest request,
            Authentication authentication) {
        Long userId = userResolver.requireUserId(authentication);
        return ResponseEntity.ok(reviewService.updateDraft(reviewId, userId, request));
    }

    @GetMapping("/api/users/{userId}/reviews")
    public ResponseEntity<Page<PublicReviewDto>> getPublicUserReviews(
            @PathVariable Long userId,
            @PageableDefault(size = 20) Pageable pageable) {
        return ResponseEntity.ok(reviewService.getPublicUserReviews(userId, pageable));
    }

    @GetMapping("/api/users/{userId}/rating")
    public ResponseEntity<UserRatingAggregateDto> getUserRating(@PathVariable Long userId) {
        return ResponseEntity.ok(reviewService.getUserRatingAggregate(userId));
    }

    @GetMapping("/api/skills/{skillId}/rating")
    public ResponseEntity<SkillRatingAggregateDto> getSkillRating(@PathVariable Long skillId) {
        return ResponseEntity.ok(reviewService.getSkillRatingAggregate(skillId));
    }
}
