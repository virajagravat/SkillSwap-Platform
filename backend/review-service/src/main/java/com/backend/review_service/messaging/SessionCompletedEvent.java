package com.backend.review_service.messaging;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Event payload consumed from Session Service when a session completes.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SessionCompletedEvent {

    private UUID eventId;
    private UUID exchangeId;
    private Instant completedAt;
    private List<Long> participantIds;
    private List<TeachingResponsibility> teachingResponsibilities;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class TeachingResponsibility {
        private Long teacherId;
        private List<Long> skillIds;
    }
}
