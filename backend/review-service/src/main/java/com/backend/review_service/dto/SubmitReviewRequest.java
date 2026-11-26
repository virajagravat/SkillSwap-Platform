package com.backend.review_service.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Request body for submitting a review (overallRating is mandatory).
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SubmitReviewRequest {

    @NotNull(message = "overallRating is required when submitting a review")
    @Min(value = 1, message = "overallRating must be between 1 and 5")
    @Max(value = 5, message = "overallRating must be between 1 and 5")
    private Integer overallRating;

    @Size(max = 1000, message = "feedback must not exceed 1000 characters")
    private String feedback;

    @Valid
    private List<SkillRatingDto> skillRatings;
}
