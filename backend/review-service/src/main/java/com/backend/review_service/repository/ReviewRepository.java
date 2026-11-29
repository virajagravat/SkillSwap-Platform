package com.backend.review_service.repository;

import com.backend.review_service.entity.Review;
import com.backend.review_service.enums.ReviewStatus;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ReviewRepository extends JpaRepository<Review, UUID> {

    List<Review> findByExchangeId(UUID exchangeId);

    Optional<Review> findByExchangeIdAndReviewerId(UUID exchangeId, Long reviewerId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM Review r WHERE r.exchangeId = :exchangeId ORDER BY r.reviewId ASC")
    List<Review> findByExchangeIdForUpdate(@Param("exchangeId") UUID exchangeId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM Review r WHERE r.reviewId = :reviewId")
    Optional<Review> findByIdForUpdate(@Param("reviewId") UUID reviewId);

    Page<Review> findByReviewerIdAndStatusOrderByDeadlineAtAsc(Long reviewerId, ReviewStatus status, Pageable pageable);

    Page<Review> findByRevieweeIdAndStatusOrderByPublishedAtDesc(Long revieweeId, ReviewStatus status, Pageable pageable);

    @Query("SELECT DISTINCT r.exchangeId FROM Review r WHERE r.status IN :statuses AND r.deadlineAt <= :now")
    List<UUID> findOverdueExchangeIds(
            @Param("statuses") Collection<ReviewStatus> statuses,
            @Param("now") Instant now);

    @Query(value = "SELECT CURRENT_TIMESTAMP", nativeQuery = true)
    Instant currentDatabaseTimestamp();
}
