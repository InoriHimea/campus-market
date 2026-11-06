package com.campus.market.repository;

import com.campus.market.domain.Item;
import com.campus.market.domain.ItemStatus;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ItemRepository extends JpaRepository<Item, Long>, JpaSpecificationExecutor<Item> {

    List<Item> findBySellerIdOrderByCreatedAtDesc(Long sellerId);

    Page<Item> findByStatusOrderByCreatedAtAsc(ItemStatus status, Pageable pageable);

    long countByStatus(ItemStatus status);

    long countByCategoryId(Long categoryId);

    /**
     * 带条件的状态迁移：只有当前状态等于 :from 时才会更新，返回受影响行数(0 或 1)。
     * 并发下单时由数据库行锁保证只有一个事务能把 ON_SALE 改成 LOCKED。
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update Item i set i.status = :to, i.updatedAt = :now where i.id = :id and i.status = :from")
    int transition(@Param("id") Long id, @Param("from") ItemStatus from, @Param("to") ItemStatus to,
                   @Param("now") LocalDateTime now);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update Item i set i.status = :to, i.rejectReason = :reason, i.updatedAt = :now "
            + "where i.id = :id and i.status = :from")
    int transitionWithReason(@Param("id") Long id, @Param("from") ItemStatus from, @Param("to") ItemStatus to,
                             @Param("reason") String reason, @Param("now") LocalDateTime now);
}
