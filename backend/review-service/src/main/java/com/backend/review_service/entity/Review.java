package com.backend.review_service.entity;

import com.backend.review_service.enums.ReviewStatus;
import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;
import lombok.*;
import org.hibernate.annotations.UuidGenerator;

/**
 * Represents one participant's review of the other participant in a completed exchange.
 */
@Entity
@Table(
        name = "review",
        uniqueConstraints = {
                @UniqueConstraint(name = "uk_review_exchange_reviewer", columnNames = {"exchange_id", "reviewer_id"})
        },
        indexes = {
                @Index(name = "idx_review_reviewee_status_published", columnList = "reviewee_id, status, published_at"),
                @Index(name = "idx_review_reviewer_status_deadline", columnList = "reviewer_id, status, deadline_at"),
                @Index(name = "idx_review_status_deadline", columnList = "status, deadline_at")
        },
        check = {
                @CheckConstraint(
                        name = "chk_review_overall_rating_range",
                        constraint = "overall_rating IS NULL OR (overall_rating >= 1 AND overall_rating <= 5)"
                ),
                @CheckConstraint(
                        name = "chk_review_distinct_participants",
                        constraint = "reviewer_id <> reviewee_id"
                ),
                @CheckConstraint(
                        name = "chk_review_valid_status",
                        constraint = "status IN ('PENDING','SUBMITTED','PUBLISHED','EXPIRED','HIDDEN','REMOVED')"
                )
        }
)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Review {

    @Id
    @UuidGenerator
    @Column(name = "review_id", updatable = false, nullable = false)
    private UUID reviewId;

    @Column(name = "reviewer_id", nullable = false)
    private Long reviewerId;

    @Column(name = "reviewee_id", nullable = false)
    private Long revieweeId;

    @Column(name = "exchange_id", nullable = false)
    private UUID exchangeId;

    @Column(name = "overall_rating")
    private Integer overallRating;

    @Column(name = "feedback", length = 1000)
    private String feedback;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private ReviewStatus status;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "submitted_at")
    private Instant submittedAt;

    @Column(name = "published_at")
    private Instant publishedAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "deadline_at", nullable = false)
    private Instant deadlineAt;

    @PrePersist
    protected void onCreate() {
        Instant now = Instant.now();
        if (createdAt == null) {
            createdAt = now;
        }
        updatedAt = now;
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = Instant.now();
    }
}
