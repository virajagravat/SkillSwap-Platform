package com.backend.review_service.exception;

/**
 * Thrown when an operation conflicts with the current review lifecycle state or uniqueness rule.
 */
public class InvalidReviewStateException extends RuntimeException {

    public InvalidReviewStateException(String message) {
        super(message);
    }
}
