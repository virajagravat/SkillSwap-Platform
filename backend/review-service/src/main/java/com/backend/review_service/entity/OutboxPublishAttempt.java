package com.backend.review_service.entity;

import com.backend.review_service.enums.PublishAttemptStatus;
import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;
import lombok.*;

/**
 * Tracks each individual RabbitMQ publish attempt for an outbox event.
 */
@Entity
@Table(
        name = "outbox_publish_attempt",
        uniqueConstraints = {
                @UniqueConstraint(name = "uk_outbox_attempt_event_number", columnNames = {"outbox_event_id", "attempt_number"})
        },
        indexes = {
                @Index(name = "idx_outbox_attempt_status_created", columnList = "status, created_at")
        },
        check = {
                @CheckConstraint(
                        name = "chk_outbox_attempt_number_range",
                        constraint = "attempt_number >= 1 AND attempt_number <= 10"
                ),
                @CheckConstraint(
                        name = "chk_outbox_attempt_valid_status",
                        constraint = "status IN ('IN_PROGRESS','CONFIRMED','FAILED','OUTCOME_UNKNOWN')"
                )
        }
)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class OutboxPublishAttempt {

    @Id
    @Column(name = "attempt_id", updatable = false, nullable = false)
    private UUID attemptId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "outbox_event_id", nullable = false, foreignKey = @ForeignKey(name = "fk_attempt_outbox_event"))
    private OutboxEvent outboxEvent;

    @Column(name = "attempt_number", nullable = false)
    private int attemptNumber;

    @Column(name = "publisher_id", nullable = false)
    private UUID publisherId;

    @Column(name = "claim_generation", nullable = false)
    private long claimGeneration;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 24)
    private PublishAttemptStatus status;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "confirmed_at")
    private Instant confirmedAt;

    @Column(name = "error_code", length = 64)
    private String errorCode;

    @Column(name = "error_details", length = 512)
    private String errorDetails;

    @PrePersist
    protected void onCreate() {
        if (attemptId == null) {
            attemptId = UUID.randomUUID();
        }
        if (createdAt == null) {
            createdAt = Instant.now();
        }
    }
}
