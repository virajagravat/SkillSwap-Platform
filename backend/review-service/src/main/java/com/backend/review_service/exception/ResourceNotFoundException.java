package com.backend.review_service.exception;

/**
 * Thrown when a requested review or aggregate resource does not exist.
 */
public class ResourceNotFoundException extends RuntimeException {

    public ResourceNotFoundException(String message) {
        super(message);
    }
}
