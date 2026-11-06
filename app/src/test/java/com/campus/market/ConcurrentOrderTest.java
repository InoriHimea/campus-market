package com.campus.market;

import static org.assertj.core.api.Assertions.assertThat;

import com.campus.market.domain.*;
import com.campus.market.service.BusinessException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

class ConcurrentOrderTest extends AbstractIntegrationTest {

    private record Outcome(int success, int businessRejected, List<Throwable> unexpected) {}

    private Outcome race(int threads, Long itemId, List<User> buyers) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CyclicBarrier barrier = new CyclicBarrier(threads);
        AtomicInteger ok = new AtomicInteger();
        AtomicInteger rejected = new AtomicInteger();
        List<Throwable> unexpected = new CopyOnWriteArrayList<>();
        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            Long buyerId = buyers.get(i).getId();
            futures.add(pool.submit(() -> {
                try {
                    barrier.await(10, TimeUnit.SECONDS);
                    place(buyerId, itemId);
                    ok.incrementAndGet();
                } catch (BusinessException e) {
                    rejected.incrementAndGet();
                } catch (Throwable t) {
                    unexpected.add(t);
                }
            }));
        }
        for (Future<?> f : futures) {
            f.get(60, TimeUnit.SECONDS);
        }
        pool.shutdown();
        return new Outcome(ok.get(), rejected.get(), unexpected);
    }

    @Test
    @DisplayName("并发：20 个买家同时抢购同一件商品，恰好 1 个下单成功，其余 19 个被业务规则拒绝；库中仅 1 张有效订单，商品为交易中")
    void twentyBuyersOneWinner() throws Exception {
        User seller = newUser("seller");
        List<User> buyers = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            buyers.add(newUser("buyer" + i));
        }
        Item item = onSaleItem(seller, newCategory("杂项"), "唯一的二手物品", "88.00");

        Outcome r = race(20, item.getId(), buyers);

        assertThat(r.unexpected()).as("不应出现业务异常以外的错误").isEmpty();
        assertThat(r.success()).isEqualTo(1);
        assertThat(r.businessRejected()).isEqualTo(19);
        assertThat(orderRepo.countByItemId(item.getId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from orders where item_id = ? and status = 'PENDING_PAYMENT'", Integer.class, item.getId())).isEqualTo(1);
        assertThat(statusOf(item.getId())).isEqualTo(ItemStatus.LOCKED);
    }

    @RepeatedTest(5)
    @DisplayName("并发(重复 5 轮)：每轮 20 个线程抢同一商品，每轮都恰好 1 个成功")
    void repeatedRaceAlwaysOneWinner() throws Exception {
        User seller = newUser("seller");
        List<User> buyers = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            buyers.add(newUser("buyer" + i));
        }
        Item item = onSaleItem(seller, newCategory("杂项"), "抢购品", "10.00");

        Outcome r = race(20, item.getId(), buyers);

        assertThat(r.unexpected()).isEmpty();
        assertThat(r.success()).isEqualTo(1);
        assertThat(orderRepo.countByItemId(item.getId())).isEqualTo(1);
    }

    @Test
    @DisplayName("并发：取消订单让商品回到在售后，再次 20 线程竞争仍然只有 1 个成功(取消不会造成超卖)")
    void raceAfterCancelStillSingleWinner() throws Exception {
        User seller = newUser("seller");
        List<User> buyers = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            buyers.add(newUser("buyer" + i));
        }
        Item item = onSaleItem(seller, newCategory("杂项"), "反复上架品", "66.00");
        TradeOrder first = place(buyers.get(0).getId(), item.getId());
        orderService.cancel(buyers.get(0).getId(), first.getId());
        assertThat(statusOf(item.getId())).isEqualTo(ItemStatus.ON_SALE);

        Outcome r = race(20, item.getId(), buyers);

        assertThat(r.unexpected()).isEmpty();
        assertThat(r.success()).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from orders where item_id = ? and status <> 'CANCELLED'", Integer.class, item.getId())).isEqualTo(1);
        assertThat(orderRepo.countByItemId(item.getId())).isEqualTo(2);
    }

    @Test
    @DisplayName("数据库兜底：绕过应用层直接插入第二张有效订单，被部分唯一索引 uk_orders_item_active 拒绝")
    void databaseConstraintBlocksSecondActiveOrder() {
        User seller = newUser("seller");
        User b1 = newUser("b1");
        User b2 = newUser("b2");
        Item item = onSaleItem(seller, newCategory("杂项"), "商品", "10.00");
        place(b1.getId(), item.getId());

        org.junit.jupiter.api.Assertions.assertThrows(org.springframework.dao.DuplicateKeyException.class, () ->
                jdbc.update("insert into orders (order_no, item_id, buyer_id, seller_id, amount, status) values ('X1', ?, ?, ?, 10, 'PENDING_PAYMENT')",
                        item.getId(), b2.getId(), seller.getId()));
        // 已取消的历史订单不受约束影响：同一商品可以有多张已取消订单
        jdbc.update("insert into orders (order_no, item_id, buyer_id, seller_id, amount, status, cancel_reason) values ('X2', ?, ?, ?, 10, 'CANCELLED', 'BUYER')",
                item.getId(), b2.getId(), seller.getId());
        jdbc.update("insert into orders (order_no, item_id, buyer_id, seller_id, amount, status, cancel_reason) values ('X3', ?, ?, ?, 10, 'CANCELLED', 'EXPIRED')",
                item.getId(), b2.getId(), seller.getId());
    }
}
