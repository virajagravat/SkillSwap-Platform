package com.backend.review_service.controller;

import com.backend.review_service.dto.ModerationRequest;
import com.backend.review_service.dto.ReviewResponseDto;
import com.backend.review_service.security.AuthenticatedUserResolver;
import com.backend.review_service.service.ModerationService;
import jakarta.validation.Valid;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Moderator endpoints for hiding, restoring, and permanently removing published reviews.
 */
@RestController
@RequestMapping("/api/admin/reviews")
@RequiredArgsConstructor
public class AdminModerationController {

    private final ModerationService moderationService;
    private final AuthenticatedUserResolver userResolver;

    @PostMapping("/{reviewId}/hide")
    public ResponseEntity<ReviewResponseDto> hideReview(
            @PathVariable UUID reviewId,
            @Valid @RequestBody ModerationRequest request,
            Authentication authentication) {
        Long moderatorId = userResolver.requireUserId(authentication);
        return ResponseEntity.ok(moderationService.hideReview(reviewId, moderatorId, request));
    }

    @PostMapping("/{reviewId}/restore")
    public ResponseEntity<ReviewResponseDto> restoreReview(
            @PathVariable UUID reviewId,
            @Valid @RequestBody ModerationRequest request,
            Authentication authentication) {
        Long moderatorId = userResolver.requireUserId(authentication);
        return ResponseEntity.ok(moderationService.restoreReview(reviewId, moderatorId, request));
    }

    @PostMapping("/{reviewId}/remove")
    public ResponseEntity<ReviewResponseDto> removeReview(
            @PathVariable UUID reviewId,
            @Valid @RequestBody ModerationRequest request,
            Authentication authentication) {
        Long moderatorId = userResolver.requireUserId(authentication);
        return ResponseEntity.ok(moderationService.removeReview(reviewId, moderatorId, request));
    }
}
