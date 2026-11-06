package com.campus.market;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.campus.market.config.AppUserDetails;
import com.campus.market.config.AppProperties;
import com.campus.market.domain.*;
import com.campus.market.repository.*;
import com.campus.market.service.ItemExpiryService;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.IntSupplier;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.*;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;

@Import(ItemLifecycleTest.TimeConfig.class)
class ItemLifecycleTest extends AbstractIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired ItemExpiryService itemExpiry;
    @Autowired ItemPriceHistoryRepository history;
    @Autowired ItemRefreshLogRepository refreshLogs;
    @Autowired ItemLifecycleLogRepository lifecycleLogs;
    @Autowired AppProperties props;
    @Autowired TestClock clock;
    User seller;
    Category category;

    @TestConfiguration
    static class TimeConfig {
        @Bean @Primary TestClock lifecycleClock() { return new TestClock(); }
    }
    static class TestClock extends Clock {
        volatile Instant instant = Instant.parse("2026-11-05T15:59:59Z");
        public ZoneId getZone() { return ZoneOffset.UTC; }
        public Clock withZone(ZoneId zone) { return Clock.fixed(instant, zone); }
        public Instant instant() { return instant; }
    }
    @BeforeEach void prepare() {
        clock.instant = Instant.parse("2026-11-05T15:59:59Z");
        props.getItem().setDailyRefreshLimit(3);
        props.getItem().setLifetime(Duration.ofDays(30));
        seller = approvedSeller("seller", newAdmin("boss"));
        category = newCategory("书籍");
    }
    private MockMultipartFile png() {
        return new MockMultipartFile("images", "a.png", "image/png",
                new byte[]{(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, 0});
    }
    private Item draft(boolean image) {
        return itemService.publish(seller.getId(), "草稿", "完整描述", new BigDecimal("10"), category.getId(),
                ItemCondition.GOOD, image ? List.of(png()) : List.of(), true, true);
    }
    private Item sale(String title) { return onSaleItem(seller, category, title, "10"); }
    private Item reload(Item item) { return itemRepo.findById(item.getId()).orElseThrow(); }

    @Test void draftVisibilityValidationOwnershipAndPublish() throws Exception {
        Item item = draft(false);
        User other = newUser("other");
        assertThat(item.getStatus()).isEqualTo(ItemStatus.DRAFT);
        assertThat(item.isNegotiable()).isTrue();
        assertThat(itemService.pendingPage(0).getTotalElements()).isZero();
        assertThat(itemService.search(null, null, null, null, null, 0).getTotalElements()).isZero();
        assertThatThrownBy(() -> itemService.getVisible(item.getId(), other.getId())).hasMessageContaining("不可见");
        assertThatThrownBy(() -> itemService.publishDraft(other.getId(), item.getId())).hasMessageContaining("只能操作自己");
        assertThatThrownBy(() -> itemService.publishDraft(seller.getId(), item.getId())).hasMessageContaining("1-3");
        assertThatThrownBy(() -> itemService.publish(seller.getId(), " ", "d", BigDecimal.ONE,
                category.getId(), ItemCondition.GOOD, List.of(), true, false)).hasMessageContaining("完整");
        itemService.edit(seller.getId(), item.getId(), "草稿", "完整描述", BigDecimal.TEN,
                category.getId(), ItemCondition.GOOD, List.of(png()), true, true);
        mvc.perform(post("/api/items/{id}/publish", item.getId()).with(csrf()).with(user(new AppUserDetails(seller))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status.code").value("PENDING"))
                .andExpect(jsonPath("$.negotiable").value(true)).andExpect(jsonPath("$.originPrice").value(10));
        assertThat(itemService.pendingPage(0).getTotalElements()).isEqualTo(1);
        assertThatThrownBy(() -> itemService.publishDraft(seller.getId(), item.getId())).hasMessageContaining("只有草稿");
        itemService.approve(item.getId());
        assertThat(reload(item).getExpireAt()).isEqualTo(LocalDateTime.of(2026, 12, 5, 23, 59, 59));
    }

    @Test void sellerDailyQuotaUsesShanghaiMidnightAndDoesNotExtendExpiry() {
        Item a = sale("a"), b = sale("b");
        LocalDateTime expiry = a.getExpireAt();
        for (int i = 0; i < 3; i++) itemService.refresh(seller.getId(), a.getId());
        assertThatThrownBy(() -> itemService.refresh(seller.getId(), b.getId())).hasMessageContaining("次数");
        assertThat(refreshLogs.count()).isEqualTo(3);
        clock.instant = Instant.parse("2026-11-05T16:00:00Z"); // Shanghai Nov 6 midnight, still Nov 5 UTC
        itemService.refresh(seller.getId(), b.getId());
        assertThat(refreshLogs.count()).isEqualTo(4);
        assertThat(reload(a).getExpireAt()).isEqualTo(expiry);
        assertThat(reload(b).getRefreshedAt()).isEqualTo(LocalDateTime.of(2026, 11, 6, 0, 0));
        assertThat(itemService.search(null, null, null, null, null, 0).getContent()).extracting(Item::getId)
                .containsExactly(b.getId(), a.getId());
        props.getItem().setDailyRefreshLimit(1);
        assertThatThrownBy(() -> itemService.refresh(seller.getId(), a.getId())).hasMessageContaining("次数");
    }

    @Test void priceHistoryAndFavoriteDropNotificationsIncludeEditsButNotNoopOrIncrease() {
        Item item = sale("教材");
        User a = newUser("alice"), b = newUser("bob");
        socialService.toggleFavorite(a.getId(), item.getId());
        socialService.toggleFavorite(b.getId(), item.getId());
        jdbc.update("insert into favorites(user_id,item_id) values (?,?)", seller.getId(), item.getId());
        itemService.changePrice(seller.getId(), item.getId(), new BigDecimal("10.00"));
        assertThat(history.count()).isZero();
        itemService.changePrice(seller.getId(), item.getId(), new BigDecimal("12"));
        assertThat(notifications.unreadCount(a.getId())).isZero();
        itemService.changePrice(seller.getId(), item.getId(), new BigDecimal("9"));
        itemService.edit(seller.getId(), item.getId(), "教材", "描述", new BigDecimal("8"), category.getId(),
                ItemCondition.GOOD, List.of(), false, false);
        assertThat(history.findByItemIdOrderByIdAsc(item.getId())).extracting(ItemPriceHistory::getOldPrice)
                .containsExactly(new BigDecimal("10.00"), new BigDecimal("12.00"), new BigDecimal("9.00"));
        assertThat(notifications.unreadCount(a.getId())).isEqualTo(2);
        assertThat(notifications.unreadCount(b.getId())).isEqualTo(2);
        assertThat(notifications.page(seller.getId(), 0).getContent()).noneMatch(n -> n.getType() == Notification.Type.ITEM_PRICE_DROP);
        assertThat(reload(item).getOriginPrice()).isEqualByComparingTo("10");
        assertThatThrownBy(() -> itemService.changePrice(seller.getId(), item.getId(), BigDecimal.ONE)).hasMessageContaining("在售");
    }

    @Test void ownershipStatusAndPriceBoundsAreEnforced() throws Exception {
        Item item = sale("商品");
        User other = approvedSeller("other", newAdmin("admin2"));
        assertThatThrownBy(() -> itemService.refresh(other.getId(), item.getId())).hasMessageContaining("只能操作自己");
        assertThatThrownBy(() -> itemService.changePrice(other.getId(), item.getId(), BigDecimal.ONE)).hasMessageContaining("只能操作自己");
        for (String invalid : List.of("0", "-1", "100000000")) {
            assertThatThrownBy(() -> itemService.changePrice(seller.getId(), item.getId(), new BigDecimal(invalid)))
                    .hasMessageContaining("价格");
        }
        mvc.perform(post("/api/items/{id}/price", item.getId()).with(csrf()).with(user(new AppUserDetails(seller)))
                .contentType("application/json").content("{\"price\":0}")) .andExpect(status().isBadRequest());
        itemService.changePrice(seller.getId(), item.getId(), new BigDecimal("0.01"));
        itemService.changePrice(seller.getId(), item.getId(), new BigDecimal("99999999.99"));
        place(newUser("buyer").getId(), item.getId());
        assertThatThrownBy(() -> itemService.refresh(seller.getId(), item.getId())).hasMessageContaining("在售");
        assertThatThrownBy(() -> itemService.changePrice(seller.getId(), item.getId(), BigDecimal.ONE)).hasMessageContaining("在售");
    }

    @Test void suspendedAndUnverifiedSellersCannotUseLifecycleEntryPoints() {
        Item item = sale("商品"), draft = draft(true);
        jdbc.update("update users set seller_status='SUSPENDED' where id=?", seller.getId());
        assertThatThrownBy(() -> itemService.refresh(seller.getId(), item.getId()))
                .isInstanceOf(com.campus.market.service.ForbiddenException.class);
        assertThatThrownBy(() -> itemService.changePrice(seller.getId(), item.getId(), BigDecimal.ONE))
                .isInstanceOf(com.campus.market.service.ForbiddenException.class);
        assertThatThrownBy(() -> itemService.publishDraft(seller.getId(), draft.getId()))
                .isInstanceOf(com.campus.market.service.ForbiddenException.class);
        jdbc.update("update users set seller_status='NONE', campus_verified_at=null where id=?", seller.getId());
        assertThatThrownBy(() -> itemService.refresh(seller.getId(), item.getId()))
                .isInstanceOf(com.campus.market.service.ForbiddenException.class);
        assertThat(history.count()).isZero();
        assertThat(refreshLogs.count()).isZero();
        assertThat(statusOf(draft.getId())).isEqualTo(ItemStatus.DRAFT);
    }

    @Test void expiryBoundaryIdempotenceAndLockedSoldExclusion() {
        Item due = sale("到期"), future = sale("未来"), locked = sale("锁定"), sold = sale("已售");
        LocalDateTime now = LocalDateTime.of(2026, 11, 5, 23, 59, 59);
        jdbc.update("update items set expire_at=?", now);
        jdbc.update("update items set expire_at=? where id=?", now.plusNanos(1000), future.getId());
        jdbc.update("update items set status='LOCKED' where id=?", locked.getId());
        jdbc.update("update items set status='SOLD' where id=?", sold.getId());
        assertThat(itemExpiry.expireDueItems()).isEqualTo(1);
        assertThat(itemExpiry.expireDueItems()).isZero();
        assertThat(reload(due).getOffShelfReason()).isEqualTo("EXPIRED");
        assertThat(statusOf(future.getId())).isEqualTo(ItemStatus.ON_SALE);
        assertThat(statusOf(locked.getId())).isEqualTo(ItemStatus.LOCKED);
        assertThat(statusOf(sold.getId())).isEqualTo(ItemStatus.SOLD);
        assertThat(lifecycleLogs.countByItemIdAndAction(due.getId(), "EXPIRED")).isEqualTo(1);
    }

    @Test void concurrentRefreshAcrossItemsCannotOverspendSellerQuota() throws Exception {
        Item a = sale("a"), b = sale("b");
        int successes = race(8, i -> () -> {
            try { itemService.refresh(seller.getId(), i % 2 == 0 ? a.getId() : b.getId()); return 1; }
            catch (com.campus.market.service.BusinessException e) { return 0; }
        });
        assertThat(successes).isEqualTo(3);
        assertThat(refreshLogs.count()).isEqualTo(3);
    }

    @Test void concurrentExpiryScansRecordOnlyOneTransition() throws Exception {
        Item item = sale("到期");
        jdbc.update("update items set expire_at='2000-01-01' where id=?", item.getId());
        assertThat(race(4, i -> itemExpiry::expireDueItems)).isEqualTo(1);
        assertThat(lifecycleLogs.countByItemIdAndAction(item.getId(), "EXPIRED")).isEqualTo(1);
    }

    @Test void priceAndOrderRaceUseTheSameLockedPriceSnapshot() throws Exception {
        Item item = sale("竞争");
        User buyer = newUser("buyer");
        race(2, i -> () -> {
            if (i == 0) {
                try { itemService.changePrice(seller.getId(), item.getId(), new BigDecimal("7")); }
                catch (com.campus.market.service.BusinessException e) { return 0; }
            } else { place(buyer.getId(), item.getId()); }
            return 1;
        });
        var orders = orderRepo.findAll();
        assertThat(orders).hasSize(1);
        assertThat(orders.get(0).getAmount()).isEqualByComparingTo(reload(item).getPrice());
        assertThat(statusOf(item.getId())).isEqualTo(ItemStatus.LOCKED);
    }

    @Test void expiryAndOrderRaceNeverExpiresALockedItem() throws Exception {
        Item item = sale("过期竞争");
        User buyer = newUser("buyer");
        jdbc.update("update items set expire_at='2000-01-01' where id=?", item.getId());
        race(2, i -> () -> {
            if (i == 0) return itemExpiry.expireDueItems();
            try { place(buyer.getId(), item.getId()); return 1; }
            catch (com.campus.market.service.BusinessException e) { return 0; }
        });
        if (statusOf(item.getId()) == ItemStatus.LOCKED) {
            assertThat(orderRepo.count()).isEqualTo(1);
            assertThat(lifecycleLogs.count()).isZero();
        } else {
            assertThat(statusOf(item.getId())).isEqualTo(ItemStatus.OFF_SHELF);
            assertThat(orderRepo.count()).isZero();
            assertThat(lifecycleLogs.count()).isEqualTo(1);
        }
    }

    @Test void cancelledExpiredItemIsPickedUpByNextIndependentScan() {
        Item item = sale("锁定到期");
        User buyer = newUser("buyer");
        TradeOrder order = place(buyer.getId(), item.getId());
        jdbc.update("update items set expire_at='2000-01-01' where id=?", item.getId());
        assertThat(itemExpiry.expireDueItems()).isZero();
        orderService.cancel(buyer.getId(), order.getId());
        assertThat(statusOf(item.getId())).isEqualTo(ItemStatus.ON_SALE);
        assertThat(itemExpiry.expireDueItems()).isEqualTo(1);
        assertThat(reload(item).getOffShelfReason()).isEqualTo("EXPIRED");
    }

    @Test void configuredLifetimeAndMultipartDraftUpdateAreHonored() throws Exception {
        props.getItem().setLifetime(Duration.ofDays(2));
        mvc.perform(multipart("/api/items").with(csrf()).with(user(new AppUserDetails(seller)))
                        .param("title", "完整草稿").param("description", "描述").param("price", "15")
                        .param("categoryId", category.getId().toString()).param("condition", "GOOD")
                        .param("draft", "true"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.status.code").value("DRAFT"))
                .andExpect(jsonPath("$.negotiable").value(false));
        Item item = itemService.listBySeller(seller.getId()).get(0);
        mvc.perform(multipart("/api/items/{id}", item.getId()).file(png())
                        .with(request -> { request.setMethod("PUT"); return request; })
                        .with(csrf()).with(user(new AppUserDetails(seller)))
                        .param("title", "待审").param("description", "描述").param("price", "15")
                        .param("categoryId", category.getId().toString()).param("condition", "GOOD"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status.code").value("PENDING"));
        itemService.approve(item.getId());
        assertThat(reload(item).getExpireAt()).isEqualTo(LocalDateTime.of(2026, 11, 7, 23, 59, 59));
    }

    private int race(int workers, java.util.function.IntFunction<IntSupplier> action) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(workers);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Integer>> futures = new ArrayList<>();
            for (int i = 0; i < workers; i++) {
                final int index = i;
                futures.add(pool.submit(() -> { start.await(); return action.apply(index).getAsInt(); }));
            }
            start.countDown();
            int total = 0;
            for (Future<Integer> f : futures) total += f.get(20, TimeUnit.SECONDS);
            return total;
        } finally { pool.shutdownNow(); }
    }
}
