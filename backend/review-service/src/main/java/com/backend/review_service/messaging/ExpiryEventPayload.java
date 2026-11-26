package com.backend.review_service.messaging;

import java.time.Instant;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Outbox and RabbitMQ payload for exchange review expiry processing.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ExpiryEventPayload {

    private UUID eventId;
    private UUID exchangeId;
    private Instant deadlineAt;
}
