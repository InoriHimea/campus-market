package com.campus.market.repository;

import com.campus.market.domain.ItemLifecycleLog;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ItemLifecycleLogRepository extends JpaRepository<ItemLifecycleLog, Long> {
    long countByItemIdAndAction(Long itemId, String action);
}
