package com.campus.market.repository;

import com.campus.market.domain.Review;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

public interface ReviewRepository extends JpaRepository<Review, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from Review r where r.id = :id")
    Optional<Review> lockById(@Param("id") Long id);
    boolean existsByOrderIdAndFromUserId(Long orderId, Long fromUserId);
    List<Review> findByOrderIdOrderByCreatedAtAscIdAsc(Long orderId);
    List<Review> findByToUserIdOrderByCreatedAtDescIdDesc(Long toUserId);
}
