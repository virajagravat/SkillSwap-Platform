package com.backend.review_service.repository;

import com.backend.review_service.entity.OutboxPublishAttempt;
import com.backend.review_service.enums.PublishAttemptStatus;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface OutboxPublishAttemptRepository extends JpaRepository<OutboxPublishAttempt, UUID> {

    List<OutboxPublishAttempt> findByOutboxEvent_EventIdOrderByAttemptNumberAsc(UUID eventId);

    @Query("""
            SELECT a FROM OutboxPublishAttempt a
            JOIN FETCH a.outboxEvent e
            WHERE a.status = :status
              AND e.leaseUntil IS NOT NULL
              AND e.leaseUntil < :now
            """)
    List<OutboxPublishAttempt> findStaleAttemptsWithExpiredLease(
            @Param("status") PublishAttemptStatus status,
            @Param("now") Instant now);
}
