package com.campus.market.repository;

import com.campus.market.domain.CreditEvent;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

public interface CreditEventRepository extends JpaRepository<CreditEvent, Long> {
    @Modifying
    @Query(value = "insert into credit_events(user_id, delta, reason_code, ref_id, created_at) "
            + "values (:userId, :delta, :reasonCode, :refId, :now) "
            + "on conflict (user_id, reason_code, ref_id) do nothing", nativeQuery = true)
    int append(@Param("userId") Long userId, @Param("delta") int delta, @Param("reasonCode") String reasonCode,
               @Param("refId") Long refId, @Param("now") LocalDateTime now);

    List<CreditEvent> findByUserIdOrderByIdDesc(Long userId);

    @Query(value = "select count(*) from credit_events c where c.user_id = :userId "
            + "and c.reason_code = 'ORDER_CANCELLED' and not exists (select 1 "
            + "from credit_events e join orders o on o.id = e.ref_id where e.user_id = :userId "
            + "and e.reason_code = 'ORDER_COMPLETED' and o.buyer_id = :userId "
            + "and (e.created_at > c.created_at or (e.created_at = c.created_at and e.ref_id >= c.ref_id)))",
            nativeQuery = true)
    long cancellationsSinceBuyerCompletion(@Param("userId") Long userId);
}
