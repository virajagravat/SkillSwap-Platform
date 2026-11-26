package com.backend.review_service.repository;

import com.backend.review_service.entity.OutboxEvent;
import com.backend.review_service.enums.OutboxStatus;
import com.backend.review_service.service.OutboxRetryPolicy;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * Claims eligible outbox events atomically using PostgreSQL FOR UPDATE SKIP LOCKED + UPDATE RETURNING
 * (with a compatible pessimistic-lock fallback when running H2 in unit tests).
 */
@Repository
@RequiredArgsConstructor
public class OutboxClaimRepository {

    private final JdbcTemplate jdbcTemplate;
    private final EntityManager entityManager;
    private final DataSource dataSource;
    private final OutboxEventRepository outboxEventRepository;

    private volatile Boolean postgresDatabase;

    @Transactional
    public int failExhaustedPendingEvents(Instant now) {
        Instant failureCutoff = now.minus(OutboxRetryPolicy.MAX_RETRY_DURATION_MINUTES, ChronoUnit.MINUTES);
        return entityManager.createQuery("""
                UPDATE OutboxEvent o
                SET o.status = :failedStatus,
                    o.claimedBy = null,
                    o.claimedAt = null,
                    o.leaseUntil = null,
                    o.nextAttemptAt = null,
                    o.lastError = COALESCE(o.lastError, 'RETRY_LIMIT_EXHAUSTED')
                WHERE o.status = :pendingStatus
                  AND (o.leaseUntil IS NULL OR o.leaseUntil < :now)
                  AND (
                      o.attemptCount >= :maxAttempts
                      OR (o.firstFailedAt IS NOT NULL AND o.firstFailedAt <= :failureCutoff)
                  )
                """)
                .setParameter("failedStatus", OutboxStatus.FAILED)
                .setParameter("pendingStatus", OutboxStatus.PENDING)
                .setParameter("now", now)
                .setParameter("maxAttempts", OutboxRetryPolicy.MAX_ATTEMPTS)
                .setParameter("failureCutoff", failureCutoff)
                .executeUpdate();
    }

    @Transactional
    public List<OutboxEvent> claimNextBatch(UUID publisherId, int batchSize, Instant now, Instant leaseUntil) {
        failExhaustedPendingEvents(now);
        Instant failureCutoff = now.minus(OutboxRetryPolicy.MAX_RETRY_DURATION_MINUTES, ChronoUnit.MINUTES);

        if (isPostgres()) {
            String sql = """
                    WITH eligible AS (
                        SELECT event_id
                        FROM outbox_event
                        WHERE status = 'PENDING'
                          AND (next_attempt_at IS NULL OR next_attempt_at <= ?)
                          AND (lease_until IS NULL OR lease_until < ?)
                          AND attempt_count < ?
                          AND (first_failed_at IS NULL OR first_failed_at > ?)
                        ORDER BY created_at ASC
                        FOR UPDATE SKIP LOCKED
                        LIMIT ?
                    )
                    UPDATE outbox_event e
                    SET claimed_by = ?,
                        claimed_at = ?,
                        lease_until = ?,
                        claim_generation = e.claim_generation + 1
                    FROM eligible
                    WHERE e.event_id = eligible.event_id
                    RETURNING e.event_id, e.aggregate_type, e.aggregate_id, e.event_type, e.payload,
                              e.created_at, e.published_at, e.status, e.attempt_count,
                              e.first_failed_at, e.next_attempt_at, e.last_error,
                              e.claimed_by, e.claimed_at, e.lease_until, e.claim_generation
                    """;
            return jdbcTemplate.query(
                    sql,
                    OUTBOX_ROW_MAPPER,
                    Timestamp.from(now),
                    Timestamp.from(now),
                    OutboxRetryPolicy.MAX_ATTEMPTS,
                    Timestamp.from(failureCutoff),
                    batchSize,
                    publisherId,
                    Timestamp.from(now),
                    Timestamp.from(leaseUntil));
        }

        // H2 test-mode fallback using pessimistic locking.
        List<OutboxEvent> candidates = entityManager.createQuery("""
                SELECT o FROM OutboxEvent o
                WHERE o.status = :pendingStatus
                  AND (o.nextAttemptAt IS NULL OR o.nextAttemptAt <= :now)
                  AND (o.leaseUntil IS NULL OR o.leaseUntil < :now)
                  AND o.attemptCount < :maxAttempts
                  AND (o.firstFailedAt IS NULL OR o.firstFailedAt > :failureCutoff)
                ORDER BY o.createdAt ASC
                """, OutboxEvent.class)
                .setParameter("pendingStatus", OutboxStatus.PENDING)
                .setParameter("now", now)
                .setParameter("maxAttempts", OutboxRetryPolicy.MAX_ATTEMPTS)
                .setParameter("failureCutoff", failureCutoff)
                .setMaxResults(batchSize)
                .setLockMode(LockModeType.PESSIMISTIC_WRITE)
                .getResultList();

        for (OutboxEvent event : candidates) {
            event.setClaimedBy(publisherId);
            event.setClaimedAt(now);
            event.setLeaseUntil(leaseUntil);
            event.setClaimGeneration(event.getClaimGeneration() + 1);
            outboxEventRepository.save(event);
        }
        entityManager.flush();
        return candidates;
    }

    private boolean isPostgres() {
        Boolean cached = postgresDatabase;
        if (cached != null) {
            return cached;
        }
        try (Connection conn = dataSource.getConnection()) {
            DatabaseMetaData meta = conn.getMetaData();
            boolean pg = meta != null && meta.getDatabaseProductName() != null
                    && meta.getDatabaseProductName().toLowerCase().contains("postgresql");
            postgresDatabase = pg;
            return pg;
        } catch (SQLException ex) {
            return false;
        }
    }

    private static final RowMapper<OutboxEvent> OUTBOX_ROW_MAPPER = (rs, rowNum) -> {
        Timestamp publishedTs = rs.getTimestamp("published_at");
        Timestamp firstFailedTs = rs.getTimestamp("first_failed_at");
        Timestamp nextAttemptTs = rs.getTimestamp("next_attempt_at");
        Timestamp claimedTs = rs.getTimestamp("claimed_at");
        Timestamp leaseTs = rs.getTimestamp("lease_until");

        return OutboxEvent.builder()
                .eventId(rs.getObject("event_id", UUID.class))
                .aggregateType(rs.getString("aggregate_type"))
                .aggregateId(rs.getObject("aggregate_id", UUID.class))
                .eventType(rs.getString("event_type"))
                .payload(rs.getString("payload"))
                .createdAt(rs.getTimestamp("created_at").toInstant())
                .publishedAt(publishedTs != null ? publishedTs.toInstant() : null)
                .status(OutboxStatus.valueOf(rs.getString("status")))
                .attemptCount(rs.getInt("attempt_count"))
                .firstFailedAt(firstFailedTs != null ? firstFailedTs.toInstant() : null)
                .nextAttemptAt(nextAttemptTs != null ? nextAttemptTs.toInstant() : null)
                .lastError(rs.getString("last_error"))
                .claimedBy(rs.getObject("claimed_by", UUID.class))
                .claimedAt(claimedTs != null ? claimedTs.toInstant() : null)
                .leaseUntil(leaseTs != null ? leaseTs.toInstant() : null)
                .claimGeneration(rs.getLong("claim_generation"))
                .build();
    };
}
