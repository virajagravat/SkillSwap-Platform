package com.backend.review_service.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Request body for moderator hide, restore, and remove endpoints.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ModerationRequest {

    @NotBlank(message = "Moderation reason is required")
    @Size(max = 500, message = "Moderation reason must not exceed 500 characters")
    private String reason;
}
