package com.backend.session_service.messaging;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Event contract published to RabbitMQ after a SkillSwap session completes.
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
