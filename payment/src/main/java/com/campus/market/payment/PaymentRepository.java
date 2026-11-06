package com.campus.market.payment;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PaymentRepository extends JpaRepository<Payment, Long> {

    Optional<Payment> findByIdempotencyKey(String idempotencyKey);

    /**
     * 按订单编号取事务级咨询锁：同一订单的支付在数据库层面排队，事务结束自动释放。
     * 这是必需的，不是优化：支付单表有两个唯一索引（幂等键、订单进行中唯一），INSERT … ON CONFLICT 只仲裁其中一个，
     * 多线程同时插入同一订单时两个索引的等待会互相成环，PostgreSQL 报 deadlock detected（20 线程并发测试曾实测复现）。
     * 返回值没有意义，用 count 是为了让 JPA 能接收一个标量结果。
     */
    @Query(value = "select count(*) from (select pg_advisory_xact_lock(:orderId)) t", nativeQuery = true)
    long lockOrderForPayment(@Param("orderId") Long orderId);

    List<Payment> findByOrderIdOrderByCreatedAtDesc(Long orderId);

    long countByStatus(PaymentStatus status);

    /** 某订单已失败的尝试次数，用来生成下一次尝试的幂等键。 */
    long countByOrderIdAndStatus(Long orderId, PaymentStatus status);

    /**
     * 幂等插入：幂等键已存在则什么也不做并返回 0。两个并发请求同时发起同一次尝试时，
     * 后到的插入会等待先到者提交，然后因冲突返回 0，调用方据此读取已有支付单，不会重复扣款。
     */
    @Modifying
    @Query(value = "insert into payments (payment_no, order_id, payer_id, idempotency_key, channel, amount, status) "
            + "values (:paymentNo, :orderId, :payerId, :key, :channel, :amount, 'CREATED') "
            + "on conflict (idempotency_key) do nothing", nativeQuery = true)
    int insertIfAbsent(@Param("paymentNo") String paymentNo, @Param("orderId") Long orderId,
                       @Param("payerId") Long payerId, @Param("key") String key,
                       @Param("channel") String channel, @Param("amount") BigDecimal amount);

    /** 终态转换：只有仍处于 CREATED 的支付单才能被置为成功，返回受影响行数，0 表示已被别人处理。 */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update Payment p set p.status = com.campus.market.payment.PaymentStatus.SUCCEEDED, "
            + "p.channelTradeNo = :tradeNo, p.finishedAt = :now "
            + "where p.id = :id and p.status = com.campus.market.payment.PaymentStatus.CREATED")
    int markSucceeded(@Param("id") Long id, @Param("tradeNo") String tradeNo, @Param("now") LocalDateTime now);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update Payment p set p.status = com.campus.market.payment.PaymentStatus.FAILED, "
            + "p.failureReason = :reason, p.finishedAt = :now "
            + "where p.id = :id and p.status = com.campus.market.payment.PaymentStatus.CREATED")
    int markFailed(@Param("id") Long id, @Param("reason") String reason, @Param("now") LocalDateTime now);
}
