package com.backend.review_service.repository;

import com.backend.review_service.entity.OutboxEvent;
import com.backend.review_service.enums.OutboxStatus;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface OutboxEventRepository extends JpaRepository<OutboxEvent, UUID> {

    Optional<OutboxEvent> findByAggregateTypeAndAggregateIdAndEventType(
            String aggregateType,
            UUID aggregateId,
            String eventType);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT o FROM OutboxEvent o WHERE o.eventId = :eventId")
    Optional<OutboxEvent> findByIdForUpdate(@Param("eventId") UUID eventId);

    @Query("""
            SELECT o FROM OutboxEvent o
            WHERE o.status = :status
              AND (o.nextAttemptAt IS NULL OR o.nextAttemptAt <= :now)
              AND (o.leaseUntil IS NULL OR o.leaseUntil < :now)
            ORDER BY o.createdAt ASC
            """)
    List<OutboxEvent> findClaimableCandidates(
            @Param("status") OutboxStatus status,
            @Param("now") Instant now);
}
