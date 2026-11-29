package com.backend.review_service.repository;

import com.backend.review_service.entity.UserRatingAggregate;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UserRatingAggregateRepository extends JpaRepository<UserRatingAggregate, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT u FROM UserRatingAggregate u WHERE u.userId = :userId")
    Optional<UserRatingAggregate> findByIdForUpdate(@Param("userId") Long userId);
}
