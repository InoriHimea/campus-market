package com.campus.market;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.campus.market.config.AppUserDetails;
import com.campus.market.domain.*;
import com.campus.market.service.*;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class OperationsTest extends AbstractIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired DatabaseAnalyticsRecorder analytics;
    @Autowired OperationsService operations;
    @Autowired PlatformTransactionManager transactions;

    private Item item() { return onSaleItem(newUser("seller"), newCategory("书"), "数据库", "12.00"); }

    @Test
    void anonymousEventsRequireCsrfStrictShapeAndPublicItem() throws Exception {
        Item item = item();
        String valid = "{\"event\":\"item.browse\",\"itemId\":" + item.getId() + "}";
        mvc.perform(post("/api/analytics/events").contentType(MediaType.APPLICATION_JSON).content(valid))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/analytics/events").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(valid))
                .andExpect(status().isNoContent());
        for (String invalid : new String[]{
                "{\"event\":\"order.created\",\"itemId\":1}",
                "{\"event\":\"payment.succeeded\",\"itemId\":1}",
                "{\"event\":\"item.detail\",\"itemId\":1,\"email\":\"private@example.com\"}",
                "{\"event\":\"item.detail\",\"itemId\":0}",
                "{\"event\":\"item.detail\",\"itemId\":1.5}",
                "{\"event\":\"item.detail\",\"itemId\":\"1\"}", "{}", "null"}) {
            mvc.perform(post("/api/analytics/events").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(invalid))
                    .andExpect(status().isBadRequest());
        }
        mvc.perform(post("/api/analytics/events").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"event\":\"item.detail\",\"itemId\":999999}"))
                .andExpect(status().isNotFound());
        jdbc.update("UPDATE items SET status='PENDING' WHERE id=?", item.getId());
        mvc.perform(post("/api/analytics/events").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(valid))
                .andExpect(status().isNotFound());
        assertThat(analytics.counts()).containsExactlyEntriesOf(Map.of("item.browse", 1L));
        assertThat(jdbc.queryForObject("SELECT props::text FROM analytics_events", String.class)).isEqualTo("{}");
        assertThatThrownBy(() -> analytics.record("item.detail", Map.of("itemId", "1", "text", "private")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void realOrdersAndPaymentsAreTransactionalAndIdempotent() {
        Item item = item();
        User buyer = newUser("buyer");
        var tx = new TransactionTemplate(transactions);
        tx.executeWithoutResult(status -> { place(buyer.getId(), item.getId()); status.setRollbackOnly(); });
        assertThat(analytics.counts()).isEmpty();
        TradeOrder order = place(buyer.getId(), item.getId());
        assertThat(analytics.counts()).containsEntry("order.created", 1L);
        tx.executeWithoutResult(status -> {
            assertThat(orderService.pay(buyer.getId(), order.getId()).succeeded()).isTrue();
            status.setRollbackOnly();
        });
        assertThat(analytics.counts()).doesNotContainKey("payment.succeeded");
        assertThat(orderService.pay(buyer.getId(), order.getId()).succeeded()).isTrue();
        assertThatThrownBy(() -> orderService.pay(buyer.getId(), order.getId())).isInstanceOf(RuntimeException.class);
        analytics.record("payment.succeeded", Map.of("itemId", item.getId().toString(), "orderId", order.getId().toString()));
        assertThat(analytics.counts()).containsEntry("order.created", 1L).containsEntry("payment.succeeded", 1L);
        assertThat(analytics.breakdown("payment.succeeded").get("payment.succeeded"))
                .containsEntry("itemId=" + item.getId(), 1L);
        assertThat(new DatabaseAnalyticsRecorder(jdbc, Clock.systemUTC(), true).counts()).isEqualTo(analytics.counts());
    }

    @Test
    void sqlAggregatesUseHalfOpenBoundsAndRealPercentiles() {
        Item item = item();
        LocalDateTime from = LocalDateTime.parse("2026-01-01T00:00:00");
        LocalDateTime to = from.plusDays(1);
        for (String event : new String[]{"item.browse", "item.detail", "item.detail"})
            jdbc.update("INSERT INTO analytics_events(event,item_id,occurred_at) VALUES (?,?,?)", event, item.getId(), from);
        jdbc.update("INSERT INTO analytics_events(event,item_id,occurred_at) VALUES ('item.browse',?,?)", item.getId(), to);
        jdbc.update("DELETE FROM review_queue");
        for (int seconds : new int[]{10, 30, 50}) {
            jdbc.update("INSERT INTO review_queue(target_type,target_id,item_id,title,content,images,risk,hits,status,created_at,reviewed_at) "
                    + "VALUES ('ITEM',?,?,'x','','','LOW','','APPROVED',?,?)", item.getId(), item.getId(), from, from.plusSeconds(seconds));
        }
        jdbc.update("UPDATE review_queue SET status='REJECTED' WHERE reviewed_at=?", from.plusSeconds(50));
        jdbc.update("INSERT INTO review_queue(target_type,target_id,item_id,title,content,images,risk,hits,status,created_at) "
                + "VALUES ('ITEM',?,?,'x','','','LOW','','PENDING',?)", item.getId(), item.getId(), from);
        jdbc.update("INSERT INTO review_queue(target_type,target_id,item_id,title,content,images,risk,hits,status,created_at,reviewed_at) "
                + "VALUES ('ITEM',?,?,'x','','','LOW','','SUPERSEDED',?,?)", item.getId(), item.getId(), from, from.plusSeconds(999));
        var report = operations.report(item.getId(), from, to);
        assertThat(report.totals()).isEqualTo(new OperationsService.Totals(1, 2, 0, 0));
        assertThat(report.items()).hasSize(1);
        assertThat(report.review().count()).isEqualTo(3);
        assertThat(report.review().p50Seconds()).isEqualTo(30d);
        assertThat(report.review().p90Seconds()).isCloseTo(46d, within(0.00001));
        var empty = operations.report(item.getId(), to, to.plusDays(1));
        assertThat(empty.review().count()).isZero();
        assertThat(empty.review().p50Seconds()).isNull();
        assertThat(empty.review().p90Seconds()).isNull();
        assertThat(empty.totals().browse()).isEqualTo(1);
        assertThat(report.notifications()).isEqualTo(new OperationsService.Channels(true, false, false,
                "站内通知已持久化；实时推送为模拟实现，不发送真实邮件或短信"));
    }

    @Test
    void operationsRequiresSuperAndRetainsDefaultDeny() throws Exception {
        mvc.perform(get("/api/admin/operations")).andExpect(status().isUnauthorized());
        for (AdminRole role : AdminRole.values()) {
            User u = newUser("role" + role.name());
            u.setAdminRole(role); userRepo.save(u);
            mvc.perform(get("/api/admin/operations").with(user(new AppUserDetails(u))))
                    .andExpect(role == AdminRole.SUPER ? status().isOk() : status().isForbidden());
        }
        var admin = new AppUserDetails(newAdmin("admin"));
        mvc.perform(get("/api/admin/operations/unknown").with(user(admin))).andExpect(status().isForbidden());
        mvc.perform(post("/api/admin/operations").with(csrf()).with(user(admin))).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/operations").param("from", "2026-01-02T00:00:00")
                .param("to", "2026-01-01T00:00:00").with(user(admin))).andExpect(status().isBadRequest());
        mvc.perform(get("/api/admin/operations").param("from", "invalid").with(user(admin))).andExpect(status().isBadRequest());
    }
    @Test
    void itemRankingIsBoundedButTotalsIncludeEveryMatchingItem() {
        Item item = item();
        jdbc.update("INSERT INTO items(seller_id,category_id,title,description,price,item_condition,status) "
                + "SELECT seller_id,category_id,'rank-' || n,'d',price,item_condition,'ON_SALE' "
                + "FROM items CROSS JOIN generate_series(1,101) n WHERE id=?", item.getId());
        jdbc.update("INSERT INTO analytics_events(event,item_id) SELECT 'item.browse',id FROM items");
        var report = operations.report(null, null, null);
        assertThat(report.items()).hasSize(100);
        assertThat(report.totals().browse()).isEqualTo(102);
        assertThat(operations.report(item.getId(), null, null).totals().browse()).isEqualTo(1);
    }

}
