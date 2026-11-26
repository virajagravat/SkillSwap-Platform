package com.backend.review_service.entity;

import jakarta.persistence.*;
import java.util.UUID;
import lombok.*;
import org.hibernate.annotations.UuidGenerator;

/**
 * Snapshot of a skill that the reviewee taught in the completed exchange and is eligible for rating.
 */
@Entity
@Table(
        name = "review_eligible_skill",
        uniqueConstraints = {
                @UniqueConstraint(name = "uk_review_eligible_skill_review_skill", columnNames = {"review_id", "skill_id"})
        }
)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ReviewEligibleSkill {

    @Id
    @UuidGenerator
    @Column(name = "eligible_skill_id", updatable = false, nullable = false)
    private UUID eligibleSkillId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "review_id", nullable = false, foreignKey = @ForeignKey(name = "fk_eligible_skill_review"))
    private Review review;

    @Column(name = "skill_id", nullable = false)
    private Long skillId;
}
