package com.campus.market.repository;

import com.campus.market.domain.ItemRefreshLog;
import java.time.LocalDateTime;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ItemRefreshLogRepository extends JpaRepository<ItemRefreshLog, Long> {
    long countByUserIdAndCreatedAtGreaterThanEqualAndCreatedAtLessThan(Long userId, LocalDateTime start, LocalDateTime end);
}
