package com.backend.review_service.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import lombok.*;

/**
 * Materialized aggregate of published skill-specific ratings for a skill.
 */
@Entity
@Table(name = "skill_rating_aggregate")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class SkillRatingAggregate {

    @Id
    @Column(name = "skill_id", nullable = false)
    private Long skillId;

    @Column(name = "total_ratings", nullable = false)
    private long totalRatings;

    @Column(name = "rating_sum", nullable = false)
    private long ratingSum;

    @Column(name = "average_rating", precision = 4, scale = 2)
    private BigDecimal averageRating;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
