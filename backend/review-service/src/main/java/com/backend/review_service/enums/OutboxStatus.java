package com.backend.review_service.enums;

/**
 * Primary persistence states of an outbox event.
 */
public enum OutboxStatus {
    PENDING,
    PUBLISHED,
    FAILED
}
