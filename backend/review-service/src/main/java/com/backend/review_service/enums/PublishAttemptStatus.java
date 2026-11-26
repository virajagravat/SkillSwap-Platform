package com.backend.review_service.enums;

/**
 * Outcome states of a single RabbitMQ publish attempt.
 */
public enum PublishAttemptStatus {
    IN_PROGRESS,
    CONFIRMED,
    FAILED,
    OUTCOME_UNKNOWN
}
