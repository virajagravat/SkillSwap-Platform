package com.backend.review_service.repository;

import com.backend.review_service.entity.ConsumerInboxEvent;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ConsumerInboxEventRepository extends JpaRepository<ConsumerInboxEvent, UUID> {

    boolean existsByEventId(UUID eventId);
}
