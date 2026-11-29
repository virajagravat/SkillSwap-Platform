package com.backend.skill_swap_request_service.service;

import com.backend.skill_swap_request_service.dto.request.CreateRequestDto;
import com.backend.skill_swap_request_service.dto.response.SkillSwapRequestResponseDto;
import com.backend.skill_swap_request_service.entity.SkillSwapRequest;
import com.backend.skill_swap_request_service.enums.RequestStatus;
import com.backend.skill_swap_request_service.repository.SkillSwapRequestRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class SkillSwapRequestServiceTest {

    @Mock
    private SkillSwapRequestRepository repository;

    @InjectMocks
    private SkillSwapRequestService service;

    private CreateRequestDto buildDto() {
        CreateRequestDto dto = new CreateRequestDto();
        dto.setSkillId(10L);
        dto.setSenderId(1L);
        dto.setReceiverId(2L);
        dto.setRequestedDate(LocalDate.now().plusDays(1));
        dto.setRequestedStartTime(LocalTime.of(10, 0));
        dto.setRequestedEndTime(LocalTime.of(11, 0));
        dto.setMessage("Would like to learn this skill");
        return dto;
    }

    @Test
    void createRequest_rejectsDuplicateWhenOpenRequestExists() {
        CreateRequestDto dto = buildDto();
        List<RequestStatus> expectedOpenStatuses = List.of(
                RequestStatus.PENDING,
                RequestStatus.TIME_SUGGESTED,
                RequestStatus.PARTICIPANT_SUGGESTED
        );
        when(repository.existsBySenderIdAndReceiverIdAndSkillIdAndStatusIn(
                1L, 2L, 10L, expectedOpenStatuses))
                .thenReturn(true);

        ResponseStatusException ex = assertThrows(
                ResponseStatusException.class,
                () -> service.createRequest(dto, 1L, 2L)
        );

        assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
        assertTrue(ex.getReason() != null && ex.getReason().contains("already exists"));
        verify(repository, never()).save(any());
    }

    @Test
    void createRequest_allowsNewRequestWhenNoOpenRequestExists() {
        CreateRequestDto dto = buildDto();
        when(repository.existsBySenderIdAndReceiverIdAndSkillIdAndStatusIn(
                eq(1L), eq(2L), eq(10L), any()))
                .thenReturn(false);
        when(repository.save(any(SkillSwapRequest.class))).thenAnswer(inv -> {
            SkillSwapRequest req = inv.getArgument(0);
            req.setId(99L);
            return req;
        });

        SkillSwapRequestResponseDto result = service.createRequest(dto, 1L, 2L);

        assertNotNull(result);
        assertEquals(99L, result.getId());
        assertEquals(RequestStatus.PENDING, result.getStatus());
        verify(repository).save(any(SkillSwapRequest.class));
    }
}
