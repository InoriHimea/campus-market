package com.campus.market.repository;

import com.campus.market.domain.ItemPriceHistory;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ItemPriceHistoryRepository extends JpaRepository<ItemPriceHistory, Long> {
    List<ItemPriceHistory> findByItemIdOrderByIdAsc(Long itemId);
}
