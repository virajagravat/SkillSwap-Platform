package com.backend.review_service.entity;

import com.backend.review_service.enums.ModerationAction;
import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;
import lombok.*;
import org.hibernate.annotations.UuidGenerator;

/**
 * Immutable audit record for every moderator action taken on a review.
 */
@Entity
@Table(
        name = "review_moderation_audit",
        indexes = {
                @Index(name = "idx_moderation_audit_review_created", columnList = "review_id, created_at")
        },
        check = {
                @CheckConstraint(
                        name = "chk_moderation_audit_valid_action",
                        constraint = "action IN ('HIDE','RESTORE','REMOVE')"
                )
        }
)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ReviewModerationAudit {

    @Id
    @UuidGenerator
    @Column(name = "audit_id", updatable = false, nullable = false)
    private UUID auditId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "review_id", nullable = false, foreignKey = @ForeignKey(name = "fk_moderation_audit_review"))
    private Review review;

    @Column(name = "moderator_id", nullable = false)
    private Long moderatorId;

    @Enumerated(EnumType.STRING)
    @Column(name = "action", nullable = false, length = 20)
    private ModerationAction action;

    @Column(name = "reason", nullable = false, length = 500)
    private String reason;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    protected void onCreate() {
        if (createdAt == null) {
            createdAt = Instant.now();
        }
    }
}
