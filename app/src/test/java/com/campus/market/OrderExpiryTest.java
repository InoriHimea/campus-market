package com.campus.market;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.campus.market.domain.*;
import com.campus.market.service.CreditService;
import com.campus.market.service.OrderExpiryService;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

class OrderExpiryTest extends AbstractIntegrationTest {

    @Autowired TransactionTemplate tx;
    @Autowired CreditService credit;

    /** 把订单的下单时间往前推，模拟"已经过去了这么久"，比真的等待可靠。 */
    private void ageOrder(Long orderId, long minutes) {
        jdbc.update("update orders set created_at = ? where id = ?", LocalDateTime.now().minusMinutes(minutes), orderId);
    }

    @Test
    @DisplayName("超过 30 分钟未付款的订单被取消(原因 EXPIRED)，商品恢复在售；未超时的订单不受影响")
    void expiresOnlyDueOrders() {
        User seller = newUser("seller");
        User buyer = newUser("buyer");
        Category cat = newCategory("杂项");
        Item old = onSaleItem(seller, cat, "旧订单商品", "10");
        Item fresh = onSaleItem(seller, cat, "新订单商品", "20");
        TradeOrder oldOrder = place(buyer.getId(), old.getId());
        TradeOrder freshOrder = place(buyer.getId(), fresh.getId());
        ageOrder(oldOrder.getId(), 31);
        ageOrder(freshOrder.getId(), 29);

        assertThat(expiryService.expireDueOrders()).isEqualTo(1);

        TradeOrder expired = orderRepo.findById(oldOrder.getId()).orElseThrow();
        assertThat(expired.getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(expired.getCancelReason()).isEqualTo(CancelReason.EXPIRED);
        assertThat(expired.getCancelledAt()).isNotNull();
        assertThat(statusOf(old.getId())).isEqualTo(ItemStatus.ON_SALE);

        assertThat(orderRepo.findById(freshOrder.getId()).orElseThrow().getStatus()).isEqualTo(OrderStatus.PENDING_PAYMENT);
        assertThat(statusOf(fresh.getId())).isEqualTo(ItemStatus.LOCKED);
    }

    @Test
    @DisplayName("已付款订单即使下单很久也不会被超时取消；重复扫描是幂等的")
    void paidOrdersAreNeverExpiredAndScanIsIdempotent() {
        User seller = newUser("seller");
        User buyer = newUser("buyer");
        Item item = onSaleItem(seller, newCategory("杂项"), "已付款商品", "10");
        TradeOrder o = place(buyer.getId(), item.getId());
        orderService.pay(buyer.getId(), o.getId());
        ageOrder(o.getId(), 24 * 60);

        assertThat(expiryService.expireDueOrders()).isZero();
        assertThat(expiryService.expireDueOrders()).isZero();
        assertThat(orderRepo.findById(o.getId()).orElseThrow().getStatus()).isEqualTo(OrderStatus.PAID);
        assertThat(statusOf(item.getId())).isEqualTo(ItemStatus.LOCKED);
    }

    @Test
    @DisplayName("超时取消后商品可被其他买家重新下单，旧订单保持已取消，不触发 uk_orders_item_active")
    void itemCanBeBoughtAgainAfterExpiry() {
        User seller = newUser("seller");
        User b1 = newUser("buyer1");
        User b2 = newUser("buyer2");
        Item item = onSaleItem(seller, newCategory("杂项"), "抢手商品", "10");
        TradeOrder first = place(b1.getId(), item.getId());
        ageOrder(first.getId(), 45);
        expiryService.expireDueOrders();

        TradeOrder second = place(b2.getId(), item.getId());
        assertThat(second.getStatus()).isEqualTo(OrderStatus.PENDING_PAYMENT);
        assertThat(orderRepo.findById(first.getId()).orElseThrow().getStatus()).isEqualTo(OrderStatus.CANCELLED);
    }

    @Test
    @DisplayName("买家主动取消记录原因 BUYER；数据库约束保证 CANCELLED 与 cancel_reason 同时存在或同时为空")
    void buyerCancelRecordsReasonAndConstraintHolds() {
        User seller = newUser("seller");
        User buyer = newUser("buyer");
        Item item = onSaleItem(seller, newCategory("杂项"), "商品", "10");
        TradeOrder o = place(buyer.getId(), item.getId());
        orderService.cancel(buyer.getId(), o.getId());
        assertThat(orderRepo.findById(o.getId()).orElseThrow().getCancelReason()).isEqualTo(CancelReason.BUYER);

        // 绕过应用层直接写库：已取消却没有原因，必须被约束拒绝。
        assertThatThrownBy(() -> jdbc.update("update orders set cancel_reason = null where id = ?", o.getId()))
                .hasMessageContaining("ck_orders_cancel_reason");
        assertThatThrownBy(() -> jdbc.update("update orders set status = 'PAID' where id = ?", o.getId()))
                .hasMessageContaining("ck_orders_cancel_reason");
    }

    @Test
    @DisplayName("先超时后付款：订单已被扫描取消，之后的付款被拒绝，订单保持已取消")
    void payAfterExpiryIsRejected() {
        User seller = newUser("seller");
        User buyer = newUser("buyer");
        Item item = onSaleItem(seller, newCategory("杂项"), "商品", "10");
        TradeOrder o = place(buyer.getId(), item.getId());
        ageOrder(o.getId(), 40);
        assertThat(expiryService.expireDueOrders()).isEqualTo(1);

        assertThatThrownBy(() -> orderService.pay(buyer.getId(), o.getId())).hasMessageContaining("不能付款");
        assertThat(orderRepo.findById(o.getId()).orElseThrow().getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(statusOf(item.getId())).isEqualTo(ItemStatus.ON_SALE);
    }

    /**
     * 确定性交错，不靠线程调度碰运气：
     * 事务 T 按生产顺序先锁买卖双方、再锁订单行；扫描线程读到该订单已到期，随后在锁定参与者时被阻塞；
     * 等到扫描确实在等锁，T 完成付款并提交；扫描取得锁后按已提交的新状态重判条件 UPDATE，status 已是 PAID，更新 0 行。
     * 两边加锁顺序一致，不会死锁；扫描若因任何异常（含死锁中止）失败会记录 ERROR 日志，用例据此断言没有失败。
     * 注意：付款本身不检查是否超时，扫描尚未取消之前买家仍可付款(最多宽限一个扫描间隔)；这是有意的宽松策略。
     */
    @Test
    @DisplayName("并发交错：扫描阻塞在交易参与者锁上时买家付款提交，扫描重判后不取消该订单且未报错，商品保持锁定")
    void buyerWinsWhenPaymentCommitsWhileScanWaitsOnRowLock() throws Exception {
        User seller = newUser("seller");
        User buyer = newUser("buyer");
        Item item = onSaleItem(seller, newCategory("杂项"), "竞争商品", "10");
        TradeOrder o = place(buyer.getId(), item.getId());
        ageOrder(o.getId(), 40);

        ExecutorService pool = Executors.newSingleThreadExecutor();
        AtomicReference<Future<Integer>> scan = new AtomicReference<>();
        Logger expiryLog = (Logger) LoggerFactory.getLogger(OrderExpiryService.class);
        ListAppender<ILoggingEvent> logs = new ListAppender<>();
        logs.start();
        expiryLog.addAppender(logs);
        try {
            tx.executeWithoutResult(st -> {
                credit.lockUsers(List.of(buyer.getId(), seller.getId()));
                jdbc.queryForObject("select id from orders where id = ? for update", Long.class, o.getId());
                scan.set(pool.submit(() -> expiryService.expireDueOrders()));
                waitUntilSomeoneWaitsOnLock();
                orderService.pay(buyer.getId(), o.getId());
            });
            assertThat(scan.get().get(20, TimeUnit.SECONDS)).as("扫描实际取消的订单数").isZero();
        } finally {
            expiryLog.detachAppender(logs);
            pool.shutdownNow();
        }
        assertThat(logs.list).as("扫描没有因死锁或其他异常失败")
                .noneMatch(e -> e.getLevel().isGreaterOrEqual(Level.ERROR));

        TradeOrder after = orderRepo.findById(o.getId()).orElseThrow();
        assertThat(after.getStatus()).isEqualTo(OrderStatus.PAID);
        assertThat(after.getCancelReason()).isNull();
        assertThat(statusOf(item.getId())).isEqualTo(ItemStatus.LOCKED);
    }

    /** 轮询 pg_stat_activity，直到有后端正在等待锁；超时则失败，避免测试在没发生阻塞时误判通过。 */
    private void waitUntilSomeoneWaitsOnLock() {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < deadline) {
            Integer waiting = jdbc.queryForObject(
                    "select count(*) from pg_stat_activity where datname = current_database() and wait_event_type = 'Lock'",
                    Integer.class);
            if (waiting != null && waiting > 0) {
                return;
            }
            try {
                Thread.sleep(20);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        }
        throw new AssertionError("扫描线程没有在 10 秒内阻塞在行锁上，交错前提不成立");
    }
}
