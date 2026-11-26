package com.backend.review_service.security;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/**
 * Extracts the authenticated platform user ID from the verified JWT principal.
 */
@Component
public class AuthenticatedUserResolver {

    public Long requireUserId(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof Jwt jwt)) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication is required");
        }
        Object claim = jwt.getClaim("userId");
        if (claim instanceof Number number) {
            return number.longValue();
        }
        if (claim instanceof String text && !text.isBlank()) {
            try {
                return Long.parseLong(text.trim());
            } catch (NumberFormatException ignored) {
                // Fall through to 401 below when claim format is invalid.
            }
        }
        throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "JWT token does not contain a valid userId claim");
    }
}
