package com.backend.review_service.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Skill-specific rating item inside a review request or response.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SkillRatingDto {

    @NotNull(message = "skillId is required")
    @Positive(message = "skillId must be positive")
    private Long skillId;

    @NotNull(message = "rating is required")
    @Min(value = 1, message = "skill rating must be between 1 and 5")
    @Max(value = 5, message = "skill rating must be between 1 and 5")
    private Integer rating;
}
