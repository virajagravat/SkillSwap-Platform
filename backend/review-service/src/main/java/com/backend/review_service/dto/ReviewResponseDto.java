package com.backend.review_service.dto;

import com.backend.review_service.enums.ReviewStatus;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Detailed review DTO returned to authorized participants and moderators.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ReviewResponseDto {

    private UUID reviewId;
    private UUID exchangeId;
    private Long reviewerId;
    private Long revieweeId;
    private Integer overallRating;
    private String feedback;
    private ReviewStatus status;
    private Instant createdAt;
    private Instant submittedAt;
    private Instant publishedAt;
    private Instant updatedAt;
    private Instant deadlineAt;
    private List<Long> eligibleSkillIds;
    private List<SkillRatingDto> skillRatings;
}
