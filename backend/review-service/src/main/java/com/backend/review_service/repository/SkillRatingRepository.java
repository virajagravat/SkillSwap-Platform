package com.backend.review_service.repository;

import com.backend.review_service.entity.SkillRating;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SkillRatingRepository extends JpaRepository<SkillRating, UUID> {

    List<SkillRating> findByReview_ReviewId(UUID reviewId);

    List<SkillRating> findByReview_ReviewIdIn(Collection<UUID> reviewIds);

    void deleteByReview_ReviewId(UUID reviewId);
}
