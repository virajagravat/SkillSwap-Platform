package com.backend.review_service.exception;

/**
 * Signals a permanent message validation/schema failure that should go directly to the DLQ.
 */
public class NonRetryableEventException extends RuntimeException {

    public NonRetryableEventException(String message) {
        super(message);
    }
}
