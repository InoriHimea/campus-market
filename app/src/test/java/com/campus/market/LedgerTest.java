package com.campus.market;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.campus.market.domain.*;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionTemplate;

/** 担保复式账本：不变量由数据库保证，所以多数用例直接绕过应用层写库，验证库本身会拒绝。 */
class LedgerTest extends AbstractIntegrationTest {

    @org.springframework.beans.factory.annotation.Autowired TransactionTemplate tx;

    private TradeOrder paid(User seller, User buyer, String cat, String price) {
        Item item = onSaleItem(seller, newCategory(cat), "商品" + cat, price);
        TradeOrder o = place(buyer.getId(), item.getId());
        orderService.pay(buyer.getId(), o.getId());
        return o;
    }

    private Long accountId(String code) {
        return jdbc.queryForObject("select id from ledger_accounts where code = ?", Long.class, code);
    }

    @Test
    @DisplayName("付款进担保、完成放款：担保户余额恒等于已付款未完成订单的金额之和，全账本分录之和恒为 0")
    void escrowEqualsPaidButUnsettledOrders() {
        User s = newUser("seller"), b = newUser("buyer");
        TradeOrder a = paid(s, b, "甲", "100.00");
        paid(s, b, "乙", "50.50");
        paid(s, b, "丙", "20.00");
        orderService.confirm(b.getId(), a.getId());                 // 甲完成
        Item pendingItem = onSaleItem(s, newCategory("丁"), "待付", "999.00");
        place(b.getId(), pendingItem.getId());                      // 待付款，不入账

        BigDecimal expected = jdbc.queryForObject(
                "select coalesce(sum(amount), 0) from orders where status = 'PAID'", BigDecimal.class);
        assertThat(expected).isEqualByComparingTo("70.50");
        assertThat(ledger.balance("ESCROW")).isEqualByComparingTo(expected);
        assertThat(ledger.userBalance(s.getId())).isEqualByComparingTo("100.00");
        assertThat(ledger.balance("CHANNEL")).as("渠道户 = 买家净付出").isEqualByComparingTo("-170.50");
        assertThat(ledger.grandTotal()).isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("付款失败不入账：支付失败的订单在账本里没有任何账务")
    void failedPaymentLeavesNoLedgerTrace() {
        User s = newUser("seller"), b = newUser("buyer");
        Item item = onSaleItem(s, newCategory("杂项"), "余额不足品", "20.13"); // 模拟渠道：尾数 .13 失败
        TradeOrder o = place(b.getId(), item.getId());

        assertThat(orderService.pay(b.getId(), o.getId()).succeeded()).isFalse();

        assertThat(ledger.txnsOfOrder(o.getId())).isEmpty();
        assertThat(ledger.balance("ESCROW")).isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("数据库拒绝不平衡的账务：手工只插一条分录、或两条分录之和不为 0，提交时整个事务失败")
    void databaseRejectsUnbalancedTxn() {
        User s = newUser("seller"), b = newUser("buyer");
        TradeOrder o = paid(s, b, "甲", "10.00");
        Long escrow = accountId("ESCROW"), channel = accountId("CHANNEL");

        // 约束触发器是 DEFERRED，在提交时才触发；Spring 把提交失败包成 "Unable to commit..."，触发器的消息在根因里。
        // 所以断言根因消息：这样才能证明被拒绝的原因是平衡检查，而不是随便什么别的错误。
        assertThatThrownBy(() -> tx.executeWithoutResult(st -> {
            Long id = jdbc.queryForObject("insert into ledger_txns (kind, order_id) values ('REFUND', ?) returning id", Long.class, o.getId());
            jdbc.update("insert into ledger_entries (txn_id, account_id, amount) values (?, ?, ?)", id, escrow, new BigDecimal("-10.00"));
            // 只有借方，没有贷方
        })).rootCause().hasMessageContaining("必须为 0");

        assertThatThrownBy(() -> tx.executeWithoutResult(st -> {
            Long id = jdbc.queryForObject("insert into ledger_txns (kind, order_id) values ('REFUND', ?) returning id", Long.class, o.getId());
            jdbc.update("insert into ledger_entries (txn_id, account_id, amount) values (?, ?, ?)", id, escrow, new BigDecimal("-10.00"));
            jdbc.update("insert into ledger_entries (txn_id, account_id, amount) values (?, ?, ?)", id, channel, new BigDecimal("9.99"));
        })).rootCause().hasMessageContaining("必须为 0");

        assertThat(ledger.txnsOfOrder(o.getId())).extracting(t -> t.kind()).containsExactly("PAYMENT");
        assertThat(ledger.grandTotal()).isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("数据库拒绝没有分录的空账务")
    void databaseRejectsEmptyTxn() {
        User s = newUser("seller"), b = newUser("buyer");
        TradeOrder o = paid(s, b, "甲", "10.00");

        assertThatThrownBy(() -> tx.executeWithoutResult(st ->
                jdbc.update("insert into ledger_txns (kind, order_id) values ('REFUND', ?)", o.getId())))
                .rootCause().hasMessageContaining("没有任何分录");
    }

    @Test
    @DisplayName("账本只追加：分录与账务的更新、删除都被触发器拒绝")
    void ledgerIsAppendOnly() {
        User s = newUser("seller"), b = newUser("buyer");
        paid(s, b, "甲", "10.00");

        assertThatThrownBy(() -> jdbc.update("update ledger_entries set amount = amount + 1"))
                .hasMessageContaining("只能追加");
        assertThatThrownBy(() -> jdbc.update("delete from ledger_entries"))
                .hasMessageContaining("只能追加");
        assertThatThrownBy(() -> jdbc.update("update ledger_txns set memo = 'x'"))
                .hasMessageContaining("只能追加");
        assertThatThrownBy(() -> jdbc.update("delete from ledger_txns"))
                .hasMessageContaining("只能追加");
        assertThat(ledger.grandTotal()).isEqualByComparingTo("0");
        assertThat(ledger.balance("ESCROW")).isEqualByComparingTo("10.00");
    }

    @Test
    @DisplayName("同一订单同类账务至多一笔：重复放款、重复退款在数据库层面被唯一索引拒绝")
    void sameOrderSameKindOnlyOnce() {
        User s = newUser("seller"), b = newUser("buyer");
        TradeOrder o = paid(s, b, "甲", "10.00");
        orderService.confirm(b.getId(), o.getId());

        assertThatThrownBy(() -> tx.executeWithoutResult(st ->
                ledger.release(o.getId(), s.getId(), new BigDecimal("10.00"), "重复放款")))
                .hasMessageContaining("uk_ledger_txn_order_kind");
        assertThat(ledger.userBalance(s.getId())).isEqualByComparingTo("10.00");
    }

    @Test
    @DisplayName("账务金额必须为正：0 与负数被拒绝，分录金额不能为 0")
    void amountsMustBePositive() {
        User s = newUser("seller"), b = newUser("buyer");
        TradeOrder o = paid(s, b, "甲", "10.00");

        assertThatThrownBy(() -> ledger.refund(o.getId(), BigDecimal.ZERO, "x")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ledger.refund(o.getId(), new BigDecimal("-1"), "x")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> tx.executeWithoutResult(st -> {
            Long id = jdbc.queryForObject("insert into ledger_txns (kind, order_id) values ('REFUND', ?) returning id", Long.class, o.getId());
            jdbc.update("insert into ledger_entries (txn_id, account_id, amount) values (?, ?, 0)", id, accountId("ESCROW"));
        })).hasMessageContaining("amount");
    }

    @Test
    @DisplayName("账务与订单同事务：放款失败时订单状态一起回滚（完成订单后账本写入失败 => 订单仍为已付款）")
    void ledgerFailureRollsBackOrderTransition() {
        User s = newUser("seller"), b = newUser("buyer");
        TradeOrder o = paid(s, b, "甲", "10.00");
        // 预先塞入一笔同订单的 RELEASE，使 confirm 内部的放款撞唯一索引失败
        tx.executeWithoutResult(st -> {
            Long id = jdbc.queryForObject("insert into ledger_txns (kind, order_id) values ('RELEASE', ?) returning id", Long.class, o.getId());
            jdbc.update("insert into ledger_entries (txn_id, account_id, amount) values (?, ?, ?)", id, accountId("ESCROW"), new BigDecimal("-0.01"));
            jdbc.update("insert into ledger_entries (txn_id, account_id, amount) values (?, ?, ?)", id, accountId("CHANNEL"), new BigDecimal("0.01"));
        });

        assertThatThrownBy(() -> orderService.confirm(b.getId(), o.getId())).isInstanceOf(RuntimeException.class);

        assertThat(orderRepo.findById(o.getId()).orElseThrow().getStatus()).isEqualTo(OrderStatus.PAID);
        assertThat(statusOf(o.getItem().getId())).isEqualTo(ItemStatus.LOCKED);
    }
}
