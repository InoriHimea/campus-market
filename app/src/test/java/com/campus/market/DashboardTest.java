package com.campus.market;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.campus.market.config.AppUserDetails;
import com.campus.market.domain.*;
import com.campus.market.service.DashboardService;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;

class DashboardTest extends AbstractIntegrationTest {

    @Autowired DashboardService dashboard;
    @Autowired MockMvc mvc;

    @Test
    @DisplayName("指标与手工构造的数据一致：成交额只算已完成订单，已付款金额含已付款与已完成，支付成功/失败计数正确")
    void kpiMatchesKnownData() {
        User seller = newUser("seller");
        User buyer = newUser("buyer");
        Category cat = newCategory("杂项");
        Item a = onSaleItem(seller, cat, "A", "100.00");
        Item b = onSaleItem(seller, cat, "B", "50.00");
        Item c = onSaleItem(seller, cat, "C", "20.13"); // 触发模拟渠道失败
        onSaleItem(seller, cat, "D", "7.00");           // 仍在售

        TradeOrder oa = place(buyer.getId(), a.getId());
        orderService.pay(buyer.getId(), oa.getId());
        orderService.confirm(buyer.getId(), oa.getId());                 // 已完成 100
        TradeOrder ob = place(buyer.getId(), b.getId());
        orderService.pay(buyer.getId(), ob.getId());                      // 已付款 50
        TradeOrder oc = place(buyer.getId(), c.getId());
        orderService.pay(buyer.getId(), oc.getId());                      // 支付失败，订单仍待付款

        DashboardService.Kpi k = dashboard.kpi();
        assertThat(k.users()).isEqualTo(2);
        assertThat(k.orders()).isEqualTo(3);
        assertThat(k.completedOrders()).isEqualTo(1);
        assertThat(k.turnover()).isEqualByComparingTo("100.00");
        assertThat(k.paidAmount()).isEqualByComparingTo("150.00");
        assertThat(k.onSaleItems()).isEqualTo(1);
        assertThat(k.paymentSucceeded()).isEqualTo(2);
        assertThat(k.paymentFailed()).isEqualTo(1);
    }

    @Test
    @DisplayName("复算：仪表盘每个聚合数字与另一条独立的 SQL 结果相等（订单状态分布、商品状态分布、趋势合计）")
    void aggregatesMatchIndependentQueries() {
        User seller = newUser("seller");
        User buyer = newUser("buyer");
        Category cat = newCategory("杂项");
        for (int i = 0; i < 4; i++) {
            Item it = onSaleItem(seller, cat, "商品" + i, String.valueOf(10 + i));
            TradeOrder o = place(buyer.getId(), it.getId());
            if (i % 2 == 0) { orderService.pay(buyer.getId(), o.getId()); }
            if (i == 0) { orderService.confirm(buyer.getId(), o.getId()); }
        }
        DashboardService.Dashboard d = dashboard.load(null);
        assertThat(d.recentAudits()).isEmpty();

        for (var e : d.orderStatus().entrySet()) {
            assertThat(jdbc.queryForObject("select count(*) from orders where status = ?", Long.class, e.getKey())).isEqualTo(e.getValue());
        }
        assertThat(d.orderStatus().values().stream().mapToLong(Long::longValue).sum()).isEqualTo(d.kpi().orders());
        for (var e : d.itemStatus().entrySet()) {
            assertThat(jdbc.queryForObject("select count(*) from items where status = ?", Long.class, e.getKey())).isEqualTo(e.getValue());
        }
        // 趋势窗口内的"新订单"合计 = 窗口内按 created_at 直接数出来的订单数
        long trendNew = d.trend().stream().mapToLong(DashboardService.DayPoint::newOrders).sum();
        long direct = jdbc.queryForObject("select count(*) from orders where created_at::date >= current_date - ?", Long.class, DashboardService.TREND_DAYS - 1);
        assertThat(trendNew).isEqualTo(direct);
        BigDecimal trendTurnover = d.trend().stream().map(DashboardService.DayPoint::turnover).reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(trendTurnover).isEqualByComparingTo(d.kpi().turnover()); // 数据都是今天产生的，窗口内成交额应等于总成交额
    }

    @Test
    @DisplayName("退款与担保户：退款订单计入退款笔数与金额，不计入成交额；担保户余额等于仍已付款的订单金额，并与账本直接求和一致")
    void refundAndEscrowFiguresMatchLedgerAndOrders() {
        User seller = newUser("seller");
        User buyer = newUser("buyer");
        Category cat = newCategory("杂项");
        Item a = onSaleItem(seller, cat, "A", "100.00");
        Item b = onSaleItem(seller, cat, "B", "50.00");
        Item c = onSaleItem(seller, cat, "C", "30.00");

        TradeOrder oa = place(buyer.getId(), a.getId());
        orderService.pay(buyer.getId(), oa.getId());
        orderService.confirm(buyer.getId(), oa.getId());      // 已完成 100，放款给卖家
        TradeOrder ob = place(buyer.getId(), b.getId());
        orderService.pay(buyer.getId(), ob.getId());
        orderService.refund(seller.getId(), ob.getId());      // 已退款 50，回渠道
        TradeOrder oc = place(buyer.getId(), c.getId());
        orderService.pay(buyer.getId(), oc.getId());          // 仍在担保 30

        DashboardService.Kpi k = dashboard.kpi();
        assertThat(k.refundedOrders()).isEqualTo(1);
        assertThat(k.refundedAmount()).isEqualByComparingTo("50.00");
        assertThat(k.turnover()).isEqualByComparingTo("100.00");   // 退款不进成交额
        assertThat(k.heldAmount()).isEqualByComparingTo("30.00");
        assertThat(k.escrowBalance()).isEqualByComparingTo("30.00");
        BigDecimal direct = jdbc.queryForObject("""
                select coalesce(sum(e.amount), 0) from ledger_entries e
                join ledger_accounts a on a.id = e.account_id where a.code = 'ESCROW'""", BigDecimal.class);
        assertThat(k.escrowBalance()).isEqualByComparingTo(direct);
    }

    @Test
    @DisplayName("没有任何订单时，退款与担保户数字都是 0，不是 null")
    void emptyDatabaseGivesZeroRefundAndEscrow() {
        DashboardService.Kpi k = dashboard.kpi();
        assertThat(k.refundedOrders()).isZero();
        assertThat(k.refundedAmount()).isEqualByComparingTo("0");
        assertThat(k.escrowBalance()).isEqualByComparingTo("0");
        assertThat(k.heldAmount()).isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("趋势连续：窗口内每天都有一个点，没有订单的日子是 0；日期严格递增，最后一天是今天")
    void trendHasOnePointPerDayIncludingEmptyDays() {
        var t = dashboard.trend();
        assertThat(t).hasSize(DashboardService.TREND_DAYS);
        assertThat(t.get(t.size() - 1).day()).isEqualTo(LocalDate.now());
        for (int i = 1; i < t.size(); i++) {
            assertThat(t.get(i).day()).isEqualTo(t.get(i - 1).day().plusDays(1));
        }
        assertThat(t).allSatisfy(p -> { assertThat(p.newOrders()).isZero(); assertThat(p.turnover()).isEqualByComparingTo("0"); });
    }

    @Test
    @DisplayName("往昨天移动一张订单的完成时间，趋势里它出现在昨天而不是今天（按 completed_at 归日）")
    void trendBucketsByCompletionDate() {
        User seller = newUser("seller");
        User buyer = newUser("buyer");
        Item it = onSaleItem(seller, newCategory("杂项"), "商品", "80.00");
        TradeOrder o = place(buyer.getId(), it.getId());
        orderService.pay(buyer.getId(), o.getId());
        orderService.confirm(buyer.getId(), o.getId());
        jdbc.update("update orders set completed_at = completed_at - interval '1 day' where id = ?", o.getId());

        var t = dashboard.trend();
        var today = t.get(t.size() - 1);
        var yesterday = t.get(t.size() - 2);
        assertThat(yesterday.completedOrders()).isEqualTo(1);
        assertThat(yesterday.turnover()).isEqualByComparingTo("80.00");
        assertThat(today.completedOrders()).isZero();
        assertThat(today.newOrders()).isEqualTo(1); // 下单时间仍是今天
    }

    @Test
    @DisplayName("接口权限：未登录 401（不是 302 重定向），普通用户 403，管理员 200 并返回 JSON 结构")
    void apiAccessControl() throws Exception {
        User admin = newAdmin("root");
        User normal = newUser("normal");

        mvc.perform(get("/api/admin/dashboard")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/dashboard").with(user(new AppUserDetails(normal)))).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/dashboard").with(user(new AppUserDetails(admin))))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("application/json"))
                .andExpect(jsonPath("$.kpi.users").value(2))
                .andExpect(jsonPath("$.trend.length()").value(DashboardService.TREND_DAYS))
                .andExpect(header().string("Content-Security-Policy", containsString("default-src 'none'")));
    }
}
