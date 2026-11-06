package com.campus.market.repository;

import com.campus.market.domain.ReviewEntry;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

public interface ReviewQueueRepository extends JpaRepository<ReviewEntry, Long> {
    Page<ReviewEntry> findByStatusOrderByCreatedAtAscIdAsc(String status, Pageable page);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select q from ReviewEntry q where q.id = :id")
    Optional<ReviewEntry> lockById(@Param("id") Long id);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select q from ReviewEntry q where q.targetType = :type and q.targetId = :id and q.status = 'PENDING' order by q.id")
    List<ReviewEntry> lockPending(@Param("type") String type, @Param("id") Long id);
}
