package com.backend.review_service.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Public view of a published review (never exposes private/unpublished states).
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PublicReviewDto {

    private UUID reviewId;
    private UUID exchangeId;
    private Long reviewerId;
    private Long revieweeId;
    private Integer overallRating;
    private String feedback;
    private Instant publishedAt;
    private List<SkillRatingDto> skillRatings;
}
