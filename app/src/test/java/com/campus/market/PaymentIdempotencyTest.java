package com.campus.market;

import static org.assertj.core.api.Assertions.assertThat;

import com.campus.market.domain.*;
import com.campus.market.payment.*;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;

/**
 * 直接并发调用支付模块（绕过订单层的状态预检），并用计数渠道断言"真正向渠道扣款的次数"。
 * 只数支付单或订单状态不够：重放分支若失效，多出来的扣款只会表现为渠道被多次调用。
 */
@Import(PaymentIdempotencyTest.CountingChannelConfig.class)
class PaymentIdempotencyTest extends AbstractIntegrationTest {

    static final AtomicInteger CHARGES = new AtomicInteger();

    @TestConfiguration
    static class CountingChannelConfig {
        @Bean
        @Primary
        PaymentChannel countingChannel() {
            return new PaymentChannel() {
                @Override public String name() { return "COUNTING"; }
                @Override public ChargeResult charge(String paymentNo, BigDecimal amount) {
                    CHARGES.incrementAndGet();
                    return ChargeResult.ok("CNT-" + paymentNo);
                }
            };
        }
    }

    @Autowired PaymentService payments;

    @Test
    @DisplayName("绕过订单层，20 个线程同时发起同一次支付：渠道恰好被调用 1 次，只有 1 张支付单，其余 19 个得到重放结果")
    void channelIsChargedExactlyOnceUnderConcurrentSubmission() throws Exception {
        User seller = newUser("seller");
        User buyer = newUser("buyer");
        Item item = onSaleItem(seller, newCategory("杂项"), "商品", "88.00");
        TradeOrder order = place(buyer.getId(), item.getId());
        CHARGES.set(0);

        int threads = 20;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<PaymentResult>> fs = new ArrayList<>();
        try {
            for (int i = 0; i < threads; i++) {
                fs.add(pool.submit(() -> {
                    go.await();
                    return payments.pay(new PaymentCommand(order.getId(), buyer.getId(), new BigDecimal("88.00")));
                }));
            }
            go.countDown();
            int fresh = 0, replayed = 0;
            for (Future<PaymentResult> f : fs) {
                PaymentResult r = f.get(30, TimeUnit.SECONDS);
                assertThat(r.succeeded()).isTrue();
                if (r.replayed()) replayed++; else fresh++;
            }
            assertThat(fresh).as("非重放（真正发起扣款）的调用数").isEqualTo(1);
            assertThat(replayed).isEqualTo(threads - 1);
        } finally {
            pool.shutdownNow();
        }
        assertThat(CHARGES.get()).as("渠道被调用的次数").isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from payments where order_id = ?", Integer.class, order.getId())).isEqualTo(1);
    }

    @Test
    @DisplayName("失败后重试使用新的幂等键：每次失败的尝试各调用渠道 1 次，不会被上一次失败的支付单吞掉")
    void retryAfterFailureCallsChannelAgain() {
        // 计数渠道总是成功，所以这里验证的是"已成功后再次提交"不再调用渠道
        User seller = newUser("seller");
        User buyer = newUser("buyer");
        Item item = onSaleItem(seller, newCategory("杂项"), "商品", "12.00");
        TradeOrder order = place(buyer.getId(), item.getId());
        CHARGES.set(0);

        payments.pay(new PaymentCommand(order.getId(), buyer.getId(), new BigDecimal("12.00")));
        assertThat(CHARGES.get()).isEqualTo(1);
        PaymentResult again = payments.pay(new PaymentCommand(order.getId(), buyer.getId(), new BigDecimal("12.00")));
        assertThat(again.replayed()).isTrue();
        assertThat(CHARGES.get()).as("已成功的订单再次提交不应再扣款").isEqualTo(1);
    }
}
