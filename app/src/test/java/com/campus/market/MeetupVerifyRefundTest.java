package com.campus.market;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.campus.market.domain.*;
import com.campus.market.service.BusinessException;
import com.campus.market.service.OrderService;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 面交点、面交核销码、已付款后退款：三条路径的状态、账本与竞争行为。 */
class MeetupVerifyRefundTest extends AbstractIntegrationTest {

    private User seller, buyer;

    private TradeOrder paidOrder(String price) {
        if (seller == null) {
            seller = newUser("seller");
            buyer = newUser("buyer");
        }
        // 分类名用价格区分，同一用例内多次调用不会撞唯一约束
        Item item = onSaleItem(seller, newCategory("分类" + price), "商品" + price, price);
        TradeOrder o = place(buyer.getId(), item.getId());
        orderService.pay(buyer.getId(), o.getId());
        return orderRepo.findById(o.getId()).orElseThrow();
    }
    private TradeOrder reload(TradeOrder o) { return orderRepo.findById(o.getId()).orElseThrow(); }

    // ---------------- 面交点 ----------------

    @Test
    @DisplayName("下单必须选择启用中的面交点：不选、选不存在的、选已停用的都被拒绝，且商品不被锁定")
    void placeRequiresEnabledMeetupPoint() {
        User s = newUser("seller"), b = newUser("buyer");
        Item item = onSaleItem(s, newCategory("杂项"), "书", "20");
        Long disabled = meetupService.listEnabled().get(0).getId();
        meetupService.setEnabled(disabled, false);

        assertThatThrownBy(() -> orderService.place(b.getId(), item.getId(), null, null)).hasMessageContaining("请选择面交点");
        assertThatThrownBy(() -> orderService.place(b.getId(), item.getId(), 99999L, null)).hasMessageContaining("面交点不存在");
        assertThatThrownBy(() -> orderService.place(b.getId(), item.getId(), disabled, null)).hasMessageContaining("已停用");
        assertThat(statusOf(item.getId())).isEqualTo(ItemStatus.ON_SALE);
        assertThat(orderRepo.count()).isZero();
    }

    @Test
    @DisplayName("订单保存面交点名称快照：面交点之后停用，历史订单的地点名称不变")
    void orderKeepsMeetupNameSnapshot() {
        User s = newUser("seller"), b = newUser("buyer");
        Item item = onSaleItem(s, newCategory("杂项"), "书", "20");
        MeetupPoint p = meetupService.listEnabled().get(0);
        TradeOrder o = orderService.place(b.getId(), item.getId(), p.getId(), null);

        meetupService.setEnabled(p.getId(), false);

        TradeOrder again = reload(o);
        assertThat(again.getMeetupPointName()).isEqualTo(p.getName());
        assertThat(again.getMeetupPointId()).isEqualTo(p.getId());
    }

    // ---------------- 核销码 ----------------

    @Test
    @DisplayName("正确核销码：订单完成、商品售出、款项从担保户放给卖家、核销码被清除")
    void correctCodeCompletesAndReleasesFunds() {
        TradeOrder o = paidOrder("100.00");
        String code = orderService.issueVerifyCode(buyer.getId(), o.getId());

        OrderService.VerifyOutcome r = orderService.verify(seller.getId(), o.getId(), code);

        assertThat(r.verified()).isTrue();
        TradeOrder done = reload(o);
        assertThat(done.getStatus()).isEqualTo(OrderStatus.COMPLETED);
        assertThat(done.getVerifiedAt()).isNotNull();
        assertThat(done.isHasVerifyCode()).as("完成后核销码被清除").isFalse();
        assertThat(statusOf(o.getItem().getId())).isEqualTo(ItemStatus.SOLD);
        assertThat(ledger.balance("ESCROW")).isEqualByComparingTo("0");
        assertThat(ledger.userBalance(seller.getId())).isEqualByComparingTo("100.00");
    }

    @Test
    @DisplayName("错误核销码：订单不完成、款项仍在担保户；错误次数累计，用尽后正确码也被拒绝（锁定）")
    void wrongCodesAreCountedAndLockAfterLimit() {
        TradeOrder o = paidOrder("100.00");
        String code = orderService.issueVerifyCode(buyer.getId(), o.getId());
        String wrong = code.equals("000000") ? "000001" : "000000";

        OrderService.VerifyOutcome first = orderService.verify(seller.getId(), o.getId(), wrong);
        assertThat(first.verified()).isFalse();
        assertThat(first.remainingAttempts()).isEqualTo(4);
        assertThat(first.locked()).isFalse();
        assertThat(reload(o).getVerifyFailures()).as("失败计数必须随事务提交，而不是被回滚").isEqualTo(1);

        for (int i = 0; i < 3; i++) orderService.verify(seller.getId(), o.getId(), wrong);
        OrderService.VerifyOutcome fifth = orderService.verify(seller.getId(), o.getId(), wrong);
        assertThat(fifth.locked()).isTrue();
        assertThat(fifth.remainingAttempts()).isZero();

        // 锁定后即使输入正确的码也不能完成
        OrderService.VerifyOutcome withRight = orderService.verify(seller.getId(), o.getId(), code);
        assertThat(withRight.verified()).isFalse();
        assertThat(withRight.locked()).isTrue();
        assertThat(reload(o).getStatus()).isEqualTo(OrderStatus.PAID);
        assertThat(ledger.balance("ESCROW")).isEqualByComparingTo("100.00");
    }

    @Test
    @DisplayName("锁定后的出路：买家重新生成核销码会作废旧码并清零计数；买家也可直接确认收货")
    void regenerateClearsLockAndInvalidatesOldCode() {
        TradeOrder o = paidOrder("100.00");
        String oldCode = orderService.issueVerifyCode(buyer.getId(), o.getId());
        String wrong = oldCode.equals("000000") ? "000001" : "000000";
        for (int i = 0; i < 5; i++) orderService.verify(seller.getId(), o.getId(), wrong);
        assertThat(reload(o).getVerifyFailures()).isEqualTo(5);

        String newCode = orderService.issueVerifyCode(buyer.getId(), o.getId());
        assertThat(reload(o).getVerifyFailures()).isZero();

        if (!newCode.equals(oldCode)) { // 6 位随机码有 1/10^6 概率重复，重复时旧码恰好等于新码，不测"旧码作废"
            assertThat(orderService.verify(seller.getId(), o.getId(), oldCode).verified()).isFalse();
        }
        assertThat(orderService.verify(seller.getId(), o.getId(), newCode).verified()).isTrue();
    }

    @Test
    @DisplayName("核销权限与前置条件：非卖家不能核销、买家不能自己核销、未生成核销码不能核销、格式不对被拒")
    void verifyPreconditions() {
        TradeOrder o = paidOrder("100.00");
        User stranger = newUser("stranger");

        assertThatThrownBy(() -> orderService.verify(seller.getId(), o.getId(), "123456"))
                .hasMessageContaining("还没有生成核销码");
        String code = orderService.issueVerifyCode(buyer.getId(), o.getId());

        assertThatThrownBy(() -> orderService.verify(stranger.getId(), o.getId(), code)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> orderService.verify(buyer.getId(), o.getId(), code)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> orderService.verify(seller.getId(), o.getId(), "12ab56")).hasMessageContaining("位数字");
        assertThatThrownBy(() -> orderService.verify(seller.getId(), o.getId(), "12345")).hasMessageContaining("位数字");
        assertThat(reload(o).getStatus()).isEqualTo(OrderStatus.PAID);
        assertThat(reload(o).getVerifyFailures()).as("非卖家与格式错误不计入失败次数").isZero();
    }

    @Test
    @DisplayName("只有买家本人能为已付款订单生成核销码；待付款、已完成订单不能生成")
    void onlyBuyerCanIssueCodeForPaidOrder() {
        TradeOrder paid = paidOrder("100.00");
        assertThatThrownBy(() -> orderService.issueVerifyCode(seller.getId(), paid.getId())).isInstanceOf(BusinessException.class);

        Item item = onSaleItem(seller, newCategory("另一类"), "待付商品", "30");
        TradeOrder pending = place(buyer.getId(), item.getId());
        assertThatThrownBy(() -> orderService.issueVerifyCode(buyer.getId(), pending.getId())).isInstanceOf(BusinessException.class);

        orderService.confirm(buyer.getId(), paid.getId());
        assertThatThrownBy(() -> orderService.issueVerifyCode(buyer.getId(), paid.getId())).isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("库里不存核销码明文：只存 64 位十六进制 HMAC，且不等于明文也不等于普通 SHA-256")
    void databaseStoresOnlyKeyedHash() throws Exception {
        TradeOrder o = paidOrder("100.00");
        String code = orderService.issueVerifyCode(buyer.getId(), o.getId());

        String stored = jdbc.queryForObject("select verify_code_hash from orders where id = ?", String.class, o.getId());
        assertThat(stored).hasSize(64).matches("[0-9a-f]{64}").doesNotContain(code);
        String plainSha = java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                .digest((o.getId() + ":" + code).getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        assertThat(stored).as("必须带服务端密钥，不能是无密钥哈希").isNotEqualTo(plainSha);
    }

    @Test
    @DisplayName("并发猜码：20 个线程同时提交错误码，失败计数不会越过上限，订单不被完成")
    void concurrentGuessesCannotExceedLimit() throws Exception {
        TradeOrder o = paidOrder("100.00");
        String code = orderService.issueVerifyCode(buyer.getId(), o.getId());
        String wrong = code.equals("000000") ? "000001" : "000000";

        int threads = 20;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<OrderService.VerifyOutcome>> fs = new ArrayList<>();
        try {
            for (int i = 0; i < threads; i++) {
                fs.add(pool.submit(() -> {
                    go.await();
                    return orderService.verify(seller.getId(), o.getId(), wrong);
                }));
            }
            go.countDown();
            for (Future<OrderService.VerifyOutcome> f : fs) {
                assertThat(f.get(30, TimeUnit.SECONDS).verified()).isFalse();
            }
        } finally {
            pool.shutdownNow();
        }
        assertThat(reload(o).getVerifyFailures()).as("计数在 SQL 里被上限封顶").isEqualTo(5);
        assertThat(reload(o).getStatus()).isEqualTo(OrderStatus.PAID);
    }

    // ---------------- 退款 ----------------

    @Test
    @DisplayName("卖家退款：订单变已退款、商品回到在售、款项从担保户退回渠道、核销码被清除")
    void sellerRefundRestoresItemAndFunds() {
        TradeOrder o = paidOrder("80.00");
        orderService.issueVerifyCode(buyer.getId(), o.getId());

        orderService.refund(seller.getId(), o.getId());

        TradeOrder r = reload(o);
        assertThat(r.getStatus()).isEqualTo(OrderStatus.REFUNDED);
        assertThat(r.getRefundedAt()).isNotNull();
        assertThat(r.isHasVerifyCode()).isFalse();
        assertThat(statusOf(o.getItem().getId())).isEqualTo(ItemStatus.ON_SALE);
        assertThat(ledger.balance("ESCROW")).isEqualByComparingTo("0");
        assertThat(ledger.balance("CHANNEL")).as("付款与退款在渠道户相互抵消").isEqualByComparingTo("0");
        assertThat(ledger.userBalance(seller.getId())).isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("退款后商品可被他人重新下单（已退款订单不占用商品的有效订单唯一索引）")
    void refundedItemCanBeOrderedAgain() {
        TradeOrder o = paidOrder("80.00");
        orderService.refund(seller.getId(), o.getId());
        User other = newUser("other");

        TradeOrder second = place(other.getId(), o.getItem().getId());

        assertThat(second.getStatus()).isEqualTo(OrderStatus.PENDING_PAYMENT);
        assertThat(statusOf(o.getItem().getId())).isEqualTo(ItemStatus.LOCKED);
    }

    @Test
    @DisplayName("退款权限与状态：买家、第三人不能退款；待付款、已完成、已退款订单不能退款")
    void refundPreconditions() {
        TradeOrder o = paidOrder("80.00");
        User stranger = newUser("stranger");
        assertThatThrownBy(() -> orderService.refund(buyer.getId(), o.getId())).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> orderService.refund(stranger.getId(), o.getId())).isInstanceOf(BusinessException.class);

        Item pendingItem = onSaleItem(seller, newCategory("另一类"), "待付", "30");
        TradeOrder pending = place(buyer.getId(), pendingItem.getId());
        assertThatThrownBy(() -> orderService.refund(seller.getId(), pending.getId())).isInstanceOf(BusinessException.class);

        orderService.refund(seller.getId(), o.getId());
        assertThatThrownBy(() -> orderService.refund(seller.getId(), o.getId())).as("重复退款").isInstanceOf(BusinessException.class);
        assertThat(ledger.balance("CHANNEL")).isEqualByComparingTo("0");

        TradeOrder done = paidOrder("55.00");
        orderService.confirm(buyer.getId(), done.getId());
        assertThatThrownBy(() -> orderService.refund(seller.getId(), done.getId())).isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("已付款订单的三条出路互斥：确认收货、核销、退款竞争同一订单，恰好一个成功，账本只有对应的一笔")
    void paidOrderExitsAreMutuallyExclusive() throws Exception {
        for (int round = 0; round < 5; round++) {
            // 同一批用户跨轮复用；每轮价格不同，所以分类与商品互不冲突
            TradeOrder o = paidOrder("10." + String.format("%02d", round + 1));
            String code = orderService.issueVerifyCode(buyer.getId(), o.getId());

            ExecutorService pool = Executors.newFixedThreadPool(3);
            CountDownLatch go = new CountDownLatch(1);
            Future<Boolean> confirm = pool.submit(() -> attempt(go, () -> orderService.confirm(buyer.getId(), o.getId())));
            Future<Boolean> verify = pool.submit(() -> attempt(go, () -> {
                if (!orderService.verify(seller.getId(), o.getId(), code).verified()) throw new BusinessException("未核销");
            }));
            Future<Boolean> refund = pool.submit(() -> attempt(go, () -> orderService.refund(seller.getId(), o.getId())));
            try {
                go.countDown();
                int wins = (confirm.get(30, TimeUnit.SECONDS) ? 1 : 0) + (verify.get(30, TimeUnit.SECONDS) ? 1 : 0)
                        + (refund.get(30, TimeUnit.SECONDS) ? 1 : 0);
                assertThat(wins).as("第 " + round + " 轮成功的出路数").isEqualTo(1);
            } finally {
                pool.shutdownNow();
            }

            TradeOrder end = reload(o);
            assertThat(end.getStatus()).isIn(OrderStatus.COMPLETED, OrderStatus.REFUNDED);
            assertThat(ledger.txnsOfOrder(o.getId()).stream().map(t -> t.kind()).toList())
                    .as("账本只记付款和唯一的一条出路")
                    .containsExactly("PAYMENT", end.getStatus() == OrderStatus.COMPLETED ? "RELEASE" : "REFUND");
        }
        assertThat(ledger.balance("ESCROW")).as("所有订单都走完出路，担保户清零").isEqualByComparingTo("0");
    }

    private static boolean attempt(CountDownLatch go, Runnable r) throws InterruptedException {
        go.await();
        try {
            r.run();
            return true;
        } catch (BusinessException | IllegalStateException e) {
            return false;
        }
    }
}
