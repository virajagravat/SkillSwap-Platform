package com.backend.review_service.entity;

import jakarta.persistence.*;
import java.util.UUID;
import lombok.*;
import org.hibernate.annotations.UuidGenerator;

/**
 * Optional skill-specific rating attached to a review for an eligible taught skill.
 */
@Entity
@Table(
        name = "skill_rating",
        uniqueConstraints = {
                @UniqueConstraint(name = "uk_skill_rating_review_skill", columnNames = {"review_id", "skill_id"})
        },
        indexes = {
                @Index(name = "idx_skill_rating_skill_id", columnList = "skill_id")
        },
        check = {
                @CheckConstraint(
                        name = "chk_skill_rating_range",
                        constraint = "rating >= 1 AND rating <= 5"
                )
        }
)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class SkillRating {

    @Id
    @UuidGenerator
    @Column(name = "skill_rating_id", updatable = false, nullable = false)
    private UUID skillRatingId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "review_id", nullable = false, foreignKey = @ForeignKey(name = "fk_skill_rating_review"))
    private Review review;

    @Column(name = "skill_id", nullable = false)
    private Long skillId;

    @Column(name = "rating", nullable = false)
    private Integer rating;
}
