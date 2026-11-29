package com.backend.review_service.repository;

import com.backend.review_service.entity.ReviewModerationAudit;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ReviewModerationAuditRepository extends JpaRepository<ReviewModerationAudit, UUID> {

    List<ReviewModerationAudit> findByReview_ReviewIdOrderByCreatedAtDesc(UUID reviewId);
}
