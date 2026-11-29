package com.backend.review_service.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import lombok.*;

/**
 * Materialized aggregate of published overall ratings received by a user.
 */
@Entity
@Table(name = "user_rating_aggregate")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class UserRatingAggregate {

    @Id
    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "total_reviews", nullable = false)
    private long totalReviews;

    @Column(name = "rating_sum", nullable = false)
    private long ratingSum;

    @Column(name = "average_rating", precision = 4, scale = 2)
    private BigDecimal averageRating;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
