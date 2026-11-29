package com.backend.review_service.exception;

/**
 * Thrown when an authenticated user attempts an action they are not permitted to perform.
 */
public class ForbiddenActionException extends RuntimeException {

    public ForbiddenActionException(String message) {
        super(message);
    }
}
