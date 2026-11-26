package com.backend.review_service.repository;

import com.backend.review_service.entity.SkillRatingAggregate;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SkillRatingAggregateRepository extends JpaRepository<SkillRatingAggregate, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM SkillRatingAggregate s WHERE s.skillId = :skillId")
    Optional<SkillRatingAggregate> findByIdForUpdate(@Param("skillId") Long skillId);
}
