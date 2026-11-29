package com.backend.review_service.repository;

import com.backend.review_service.entity.ReviewEligibleSkill;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ReviewEligibleSkillRepository extends JpaRepository<ReviewEligibleSkill, UUID> {

    List<ReviewEligibleSkill> findByReview_ReviewId(UUID reviewId);

    List<ReviewEligibleSkill> findByReview_ReviewIdIn(java.util.Collection<UUID> reviewIds);

    boolean existsByReview_ReviewIdAndSkillId(UUID reviewId, Long skillId);
}
