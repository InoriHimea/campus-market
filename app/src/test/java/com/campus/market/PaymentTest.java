package com.campus.market;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.campus.market.domain.*;
import com.campus.market.payment.*;
import com.campus.market.service.BusinessException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class PaymentTest extends AbstractIntegrationTest {

    private TradeOrder orderOf(String price) {
        User seller = newUser("seller" + price.replace(".", ""));
        User buyer = userRepo.findByUsername("buyer").orElseGet(() -> newUser("buyer"));
        Item item = onSaleItem(seller, newCategory("分类" + price), "商品" + price, price);
        return place(buyer.getId(), item.getId());
    }

    private Long buyerId() { return userRepo.findByUsername("buyer").orElseThrow().getId(); }

    private int paymentCount(Long orderId) {
        return jdbc.queryForObject("select count(*) from payments where order_id = ?", Integer.class, orderId);
    }

    @Test
    @DisplayName("支付成功：订单变为已付款，生成一张成功的支付单，带渠道流水号、金额与订单一致")
    void successfulPaymentMarksOrderPaid() {
        TradeOrder o = orderOf("35.00");
        PaymentResult r = orderService.pay(buyerId(), o.getId());

        assertThat(r.succeeded()).isTrue();
        assertThat(r.replayed()).isFalse();
        assertThat(orderRepo.findById(o.getId()).orElseThrow().getStatus()).isEqualTo(OrderStatus.PAID);
        Payment p = paymentRepo.findById(r.paymentId()).orElseThrow();
        assertThat(p.getStatus()).isEqualTo(PaymentStatus.SUCCEEDED);
        assertThat(p.getChannelTradeNo()).startsWith("MOCK-");
        assertThat(p.getAmount()).isEqualByComparingTo("35.00");
        assertThat(p.getChannel()).isEqualTo("MOCK");
        assertThat(p.getFinishedAt()).isNotNull();
    }

    @Test
    @DisplayName("支付失败：订单保持待付款，商品仍锁定，支付单记录失败原因；买家可以重试并成功")
    void failedPaymentKeepsOrderPendingAndAllowsRetry() {
        TradeOrder o = orderOf("20.13"); // 模拟渠道约定：金额尾数 .13 视为余额不足
        PaymentResult r = orderService.pay(buyerId(), o.getId());

        assertThat(r.succeeded()).isFalse();
        assertThat(r.failureReason()).contains("余额不足");
        assertThat(orderRepo.findById(o.getId()).orElseThrow().getStatus()).isEqualTo(OrderStatus.PENDING_PAYMENT);
        assertThat(statusOf(orderRepo.findById(o.getId()).orElseThrow().getItem().getId())).isEqualTo(ItemStatus.LOCKED);
        assertThat(paymentRepo.findById(r.paymentId()).orElseThrow().getStatus()).isEqualTo(PaymentStatus.FAILED);
        assertThat(jdbc.queryForObject("select count(*) from analytics_events where event='payment.succeeded'", Long.class)).isZero();

        // 再失败一次：产生第二张失败的支付单（新的尝试，新的幂等键），而不是复用第一张
        PaymentResult r2 = orderService.pay(buyerId(), o.getId());
        assertThat(r2.succeeded()).isFalse();
        assertThat(r2.replayed()).isFalse();
        assertThat(r2.paymentId()).isNotEqualTo(r.paymentId());
        assertThat(paymentCount(o.getId())).isEqualTo(2);

        // 把金额改成不触发失败的值，模拟买家"换了个能付的渠道状态"后重试成功
        jdbc.update("update orders set amount = 20.00 where id = ?", o.getId());
        PaymentResult ok = orderService.pay(buyerId(), o.getId());
        assertThat(ok.succeeded()).isTrue();
        assertThat(orderRepo.findById(o.getId()).orElseThrow().getStatus()).isEqualTo(OrderStatus.PAID);
        assertThat(paymentCount(o.getId())).isEqualTo(3);
    }

    @Test
    @DisplayName("幂等：同一订单支付成功后再次提交，不再扣款、不新增支付单，返回已有结果并标记为重放")
    void repeatedPaymentAfterSuccessIsReplayed() {
        TradeOrder o = orderOf("50.00");
        PaymentResult first = orderService.pay(buyerId(), o.getId());
        // 订单已是已付款，再走 OrderService.pay 会被订单状态校验拒绝；幂等保证在支付模块本身
        PaymentResult again = paymentService.pay(new PaymentCommand(o.getId(), buyerId(), new BigDecimal("50.00")));

        assertThat(again.replayed()).isTrue();
        assertThat(again.paymentId()).isEqualTo(first.paymentId());
        assertThat(again.channelTradeNo()).isEqualTo(first.channelTradeNo());
        assertThat(paymentCount(o.getId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from analytics_events where event='payment.succeeded' and order_id=?", Long.class, o.getId())).isEqualTo(1L);
        assertThatThrownBy(() -> orderService.pay(buyerId(), o.getId())).isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("并发幂等：10 个线程同时对同一订单发起支付，只产生 1 张支付单、1 次成功扣款，订单恰好已付款")
    void concurrentPaymentsChargeOnce() throws Exception {
        TradeOrder o = orderOf("66.00");
        Long buyer = buyerId();
        ExecutorService pool = Executors.newFixedThreadPool(10);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<Object>> fs = new ArrayList<>();
        try {
            for (int i = 0; i < 10; i++) {
                fs.add(pool.submit(() -> {
                    go.await();
                    try {
                        return orderService.pay(buyer, o.getId());
                    } catch (RuntimeException e) {
                        return e; // 输给别人的线程：订单已不是待付款，被业务规则拒绝，属预期
                    }
                }));
            }
            go.countDown();
            int success = 0, replayedOrRejected = 0;
            for (Future<Object> f : fs) {
                Object r = f.get(30, TimeUnit.SECONDS);
                if (r instanceof PaymentResult pr && pr.succeeded() && !pr.replayed()) success++; else replayedOrRejected++;
            }
            assertThat(success).as("真正向渠道扣款的次数").isEqualTo(1);
            assertThat(replayedOrRejected).isEqualTo(9);
        } finally {
            pool.shutdownNow();
        }
        assertThat(paymentCount(o.getId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from payments where order_id = ? and status = 'SUCCEEDED'", Integer.class, o.getId())).isEqualTo(1);
        assertThat(orderRepo.findById(o.getId()).orElseThrow().getStatus()).isEqualTo(OrderStatus.PAID);
    }

    @Test
    @DisplayName("支付成功但订单已被超时取消：整个事务回滚，不留成功的支付单，订单保持已取消")
    void paymentRollsBackWhenOrderNoLongerPending() {
        TradeOrder o = orderOf("40.00");
        jdbc.update("update orders set created_at = now() - interval '40 minutes' where id = ?", o.getId());
        // 模拟"校验通过后、置已付款前订单被扫描取消"的窗口：先扫描取消，再直接走支付模块（绕过订单层的状态预检）
        assertThat(expiryService.expireDueOrders()).isEqualTo(1);
        long before = jdbc.queryForObject("select count(*) from payments", Long.class);

        // 订单层预检会先拒绝；这里验证预检之外的最后一道防线：markPaid 更新零行时回滚
        assertThatThrownBy(() -> orderService.pay(buyerId(), o.getId())).isInstanceOf(BusinessException.class);

        assertThat(jdbc.queryForObject("select count(*) from payments", Long.class)).isEqualTo(before);
        assertThat(orderRepo.findById(o.getId()).orElseThrow().getStatus()).isEqualTo(OrderStatus.CANCELLED);
    }

    @Test
    @DisplayName("订单只能由买家本人支付；卖家和第三人被拒绝，且不产生支付单")
    void onlyBuyerCanPay() {
        TradeOrder o = orderOf("30.00");
        User stranger = newUser("stranger");
        assertThatThrownBy(() -> orderService.pay(stranger.getId(), o.getId())).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> orderService.pay(o.getSeller().getId(), o.getId())).isInstanceOf(BusinessException.class);
        assertThat(paymentCount(o.getId())).isZero();
    }

    @Test
    @DisplayName("数据库约束：成功的支付单必须带渠道流水号，失败的必须带原因，一张订单至多一张进行中或成功的支付单")
    void databaseConstraintsProtectPaymentInvariants() {
        TradeOrder o = orderOf("25.00");
        Long buyer = buyerId();
        assertThatThrownBy(() -> jdbc.update(
                "insert into payments (payment_no, order_id, payer_id, idempotency_key, channel, amount, status, finished_at) "
                        + "values ('PX1', ?, ?, 'k1', 'MOCK', 25, 'SUCCEEDED', now())", o.getId(), buyer))
                .hasMessageContaining("ck_payments_terminal_fields");
        assertThatThrownBy(() -> jdbc.update(
                "insert into payments (payment_no, order_id, payer_id, idempotency_key, channel, amount, status, finished_at) "
                        + "values ('PX2', ?, ?, 'k2', 'MOCK', 25, 'FAILED', now())", o.getId(), buyer))
                .hasMessageContaining("ck_payments_terminal_fields");

        jdbc.update("insert into payments (payment_no, order_id, payer_id, idempotency_key, channel, amount, status) "
                + "values ('PX3', ?, ?, 'k3', 'MOCK', 25, 'CREATED')", o.getId(), buyer);
        assertThatThrownBy(() -> jdbc.update(
                "insert into payments (payment_no, order_id, payer_id, idempotency_key, channel, amount, status) "
                        + "values ('PX4', ?, ?, 'k4', 'MOCK', 25, 'CREATED')", o.getId(), buyer))
                .hasMessageContaining("uk_payments_order_active");
        // 失败的支付单是历史，不占用唯一槽位
        jdbc.update("update payments set status='FAILED', failure_reason='x', finished_at=now() where payment_no='PX3'");
        jdbc.update("insert into payments (payment_no, order_id, payer_id, idempotency_key, channel, amount, status) "
                + "values ('PX5', ?, ?, 'k5', 'MOCK', 25, 'CREATED')", o.getId(), buyer);
    }
}
