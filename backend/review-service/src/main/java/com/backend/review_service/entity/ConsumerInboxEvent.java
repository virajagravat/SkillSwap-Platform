package com.backend.review_service.entity;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;
import lombok.*;
import org.hibernate.annotations.UuidGenerator;

/**
 * Idempotency inbox log preventing duplicate processing of consumed RabbitMQ events.
 */
@Entity
@Table(
        name = "consumer_inbox_event",
        uniqueConstraints = {
                @UniqueConstraint(name = "uk_consumer_inbox_event_id", columnNames = {"event_id"})
        }
)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ConsumerInboxEvent {

    @Id
    @UuidGenerator
    @Column(name = "inbox_id", updatable = false, nullable = false)
    private UUID inboxId;

    @Column(name = "event_id", nullable = false, updatable = false)
    private UUID eventId;

    @Column(name = "event_type", nullable = false, length = 64)
    private String eventType;

    @Column(name = "processed_at", nullable = false)
    private Instant processedAt;

    @PrePersist
    protected void onCreate() {
        if (processedAt == null) {
            processedAt = Instant.now();
        }
    }
}
