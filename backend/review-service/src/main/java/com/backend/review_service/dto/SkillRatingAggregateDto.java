package com.backend.review_service.dto;

import java.math.BigDecimal;
import java.time.Instant;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Public skill rating summary.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SkillRatingAggregateDto {

    private Long skillId;
    private long totalRatings;
    private long ratingSum;
    private BigDecimal averageRating;
    private Instant updatedAt;
}
