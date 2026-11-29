package com.backend.session_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.backend.session_service.dto.SessionDto;
import com.backend.session_service.entity.SessionEntity;
import com.backend.session_service.entity.SessionStatus;
import com.backend.session_service.messaging.SessionCompletedEvent;
import com.backend.session_service.repository.SessionRepository;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;

class SessionServiceCompletionTest {

    @Test
    void completeSessionSetsCompletedAtAndPublishesCompletionEvent() {
        SessionRepository repository = mock(SessionRepository.class);
        ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
        SessionService service = new SessionService(repository, publisher);

        UUID sessionId = UUID.randomUUID();
        SessionEntity active = SessionEntity.builder()
                .sessionId(sessionId)
                .requestId(SessionService.platformIdToUuid(11L))
                .senderId(SessionService.platformIdToUuid(5L))
                .receiverId(SessionService.platformIdToUuid(9L))
                .skillName("Java")
                .skillId(42L)
                .status(SessionStatus.ACTIVE)
                .meetingLink("https://meet.jit.si/SkillSwap-" + sessionId)
                .build();

        when(repository.findById(sessionId)).thenReturn(Optional.of(active));
        when(repository.save(active)).thenAnswer(inv -> inv.getArgument(0));

        SessionDto result = service.completeSession(sessionId);

        assertThat(result.getStatus()).isEqualTo(SessionStatus.COMPLETED);
        assertThat(result.getCompletedAt()).isNotNull();
        assertThat(result.getSkillId()).isEqualTo(42L);

        ArgumentCaptor<SessionCompletedEvent> captor = ArgumentCaptor.forClass(SessionCompletedEvent.class);
        verify(publisher).publishEvent(captor.capture());

        SessionCompletedEvent event = captor.getValue();
        assertThat(event.getEventId()).isNotNull();
        assertThat(event.getExchangeId()).isEqualTo(sessionId);
        assertThat(event.getCompletedAt()).isEqualTo(result.getCompletedAt());
        assertThat(event.getParticipantIds()).containsExactly(5L, 9L);
        assertThat(event.getTeachingResponsibilities()).hasSize(1);
        assertThat(event.getTeachingResponsibilities().get(0).getTeacherId()).isEqualTo(9L);
        assertThat(event.getTeachingResponsibilities().get(0).getSkillIds()).containsExactly(42L);
    }
}
