package com.campus.market.repository;

import com.campus.market.domain.OrderStatus;
import com.campus.market.domain.TradeOrder;
import jakarta.persistence.LockModeType;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface OrderRepository extends JpaRepository<TradeOrder, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from TradeOrder o where o.id = :id")
    Optional<TradeOrder> lockById(@Param("id") Long id);

    List<TradeOrder> findByBuyerIdOrderByCreatedAtDesc(Long buyerId);

    List<TradeOrder> findBySellerIdOrderByCreatedAtDesc(Long sellerId);

    Optional<TradeOrder> findByOrderNo(String orderNo);

    long countByItemId(Long itemId);

    long countByStatus(OrderStatus status);

    @Query("select coalesce(sum(o.amount), 0) from TradeOrder o where o.status = :status")
    BigDecimal sumAmountByStatus(@Param("status") OrderStatus status);

    /** 付款：待付款 -> 已付款，仅买家本人、仅当前为待付款时生效。 */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update TradeOrder o set o.status = com.campus.market.domain.OrderStatus.PAID, o.paidAt = :now "
            + "where o.id = :id and o.buyer.id = :userId and o.status = com.campus.market.domain.OrderStatus.PENDING_PAYMENT")
    int markPaid(@Param("id") Long id, @Param("userId") Long userId, @Param("now") LocalDateTime now);

    /** 买家取消：待付款 -> 已取消（原因 BUYER），仅买家本人。 */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update TradeOrder o set o.status = com.campus.market.domain.OrderStatus.CANCELLED, o.cancelledAt = :now, "
            + "o.cancelReason = com.campus.market.domain.CancelReason.BUYER "
            + "where o.id = :id and o.buyer.id = :userId and o.status = com.campus.market.domain.OrderStatus.PENDING_PAYMENT")
    int markCancelled(@Param("id") Long id, @Param("userId") Long userId, @Param("now") LocalDateTime now);

    /**
     * 超时取消：待付款且下单时间早于 :cutoff -> 已取消（原因 EXPIRED）。不限买家身份，由系统任务调用。
     * 与买家付款/取消竞争同一行时，由数据库行锁串行化：后到者重新判断 status 条件，条件不满足则返回 0。
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update TradeOrder o set o.status = com.campus.market.domain.OrderStatus.CANCELLED, o.cancelledAt = :now, "
            + "o.cancelReason = com.campus.market.domain.CancelReason.EXPIRED "
            + "where o.id = :id and o.createdAt < :cutoff and o.status = com.campus.market.domain.OrderStatus.PENDING_PAYMENT")
    int markExpired(@Param("id") Long id, @Param("cutoff") LocalDateTime cutoff, @Param("now") LocalDateTime now);

    /** 已到期的待付款订单 id，按下单时间升序，limit 由 Pageable 控制，避免一次处理过多。 */
    @Query("select o.id from TradeOrder o where o.status = com.campus.market.domain.OrderStatus.PENDING_PAYMENT "
            + "and o.createdAt < :cutoff order by o.createdAt asc")
    List<Long> findExpiredPendingIds(@Param("cutoff") LocalDateTime cutoff,
                                     org.springframework.data.domain.Pageable limit);

    /** 确认收货：已付款 -> 已完成，仅买家本人。完成时清除核销码（约束：只有已付款订单可带码）。 */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update TradeOrder o set o.status = com.campus.market.domain.OrderStatus.COMPLETED, o.completedAt = :now, "
            + "o.verifyCodeHash = null "
            + "where o.id = :id and o.buyer.id = :userId and o.status = com.campus.market.domain.OrderStatus.PAID")
    int markCompleted(@Param("id") Long id, @Param("userId") Long userId, @Param("now") LocalDateTime now);

    /**
     * 卖家核销：已付款 -> 已完成。条件同时要求哈希相等、错误次数未超限、卖家本人，任何一项不满足返回 0。
     * 哈希比较在数据库里做：比较与状态迁移是同一条语句，不存在"先读后判"的竞态。
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update TradeOrder o set o.status = com.campus.market.domain.OrderStatus.COMPLETED, o.completedAt = :now, "
            + "o.verifiedAt = :now, o.verifyCodeHash = null "
            + "where o.id = :id and o.seller.id = :sellerId and o.status = com.campus.market.domain.OrderStatus.PAID "
            + "and o.verifyCodeHash = :hash and o.verifyFailures < :maxFailures")
    int markVerified(@Param("id") Long id, @Param("sellerId") Long sellerId, @Param("hash") String hash,
                     @Param("maxFailures") int maxFailures, @Param("now") LocalDateTime now);

    /**
     * 核销失败计数 +1：只对仍持有核销码的已付款订单、只由卖家触发，且计数不超过上限（并发错误尝试也不会越过上限）。
     * 返回 0 表示订单不在可核销状态或已达上限。
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update TradeOrder o set o.verifyFailures = o.verifyFailures + 1 "
            + "where o.id = :id and o.seller.id = :sellerId and o.status = com.campus.market.domain.OrderStatus.PAID "
            + "and o.verifyCodeHash is not null and o.verifyFailures < :maxFailures")
    int addVerifyFailure(@Param("id") Long id, @Param("sellerId") Long sellerId, @Param("maxFailures") int maxFailures);

    /** 买家生成（或重新生成）核销码：仅已付款订单、仅买家本人；新码作废旧码，错误计数清零。 */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update TradeOrder o set o.verifyCodeHash = :hash, o.verifyFailures = 0 "
            + "where o.id = :id and o.buyer.id = :userId and o.status = com.campus.market.domain.OrderStatus.PAID")
    int setVerifyCode(@Param("id") Long id, @Param("userId") Long userId, @Param("hash") String hash);

    /** 退款：已付款 -> 已退款，仅卖家本人；清除核销码。与买家确认、卖家核销竞争同一行，由行锁串行化，后到者更新 0 行。 */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update TradeOrder o set o.status = com.campus.market.domain.OrderStatus.REFUNDED, o.refundedAt = :now, "
            + "o.verifyCodeHash = null "
            + "where o.id = :id and o.seller.id = :sellerId and o.status = com.campus.market.domain.OrderStatus.PAID")
    int markRefunded(@Param("id") Long id, @Param("sellerId") Long sellerId, @Param("now") LocalDateTime now);
}
