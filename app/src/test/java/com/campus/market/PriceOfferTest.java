package com.campus.market;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.campus.market.config.AppUserDetails;
import com.campus.market.domain.*;
import com.campus.market.repository.PriceOfferRepository;
import com.campus.market.service.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.concurrent.*;
import java.util.function.Supplier;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.*;
import org.springframework.test.web.servlet.MockMvc;

@Import(PriceOfferTest.TimeConfig.class)
class PriceOfferTest extends AbstractIntegrationTest {
    @Autowired OfferService offers;
    @Autowired PriceOfferRepository offerRepo;
    @Autowired MockMvc mvc;
    @Autowired OfferClock clock;
    User seller, buyer, other;
    Item item;
    Long point;

    @TestConfiguration
    static class TimeConfig {
        @Bean @Primary OfferClock offerClock() { return new OfferClock(); }
    }
    static class OfferClock extends Clock {
        volatile Instant now = Instant.parse("2026-11-05T10:00:00Z");
        public ZoneId getZone() { return ZoneOffset.UTC; }
        public Clock withZone(ZoneId zone) { return Clock.fixed(now, zone); }
        public Instant instant() { return now; }
    }
    @BeforeEach void prepare() {
        clock.now = Instant.parse("2026-11-05T10:00:00Z");
        seller = newUser("seller"); buyer = newUser("buyer"); other = newUser("other");
        item = onSaleItem(seller, newCategory("书"), "议价书", "20");
        item.setNegotiable(true);
        itemRepo.save(item);
        point = meetupService.listEnabled().get(0).getId();
    }
    private PriceOffer quote(User who) { return offers.create(who.getId(), item.getId(), new BigDecimal("12.34"), point); }
    private PriceOffer reload(PriceOffer offer) { return offerRepo.findById(offer.getId()).orElseThrow(); }

    @Test void validatesCurrencyItemOwnershipAndEnabledPoint() {
        for (String amount : new String[]{"0", "-1", "1.001", "100000000"}) {
            assertThatThrownBy(() -> offers.create(buyer.getId(), item.getId(), new BigDecimal(amount), point))
                    .isInstanceOf(BusinessException.class);
        }
        assertThatThrownBy(() -> quote(seller)).isInstanceOf(BusinessException.class);
        meetupService.setEnabled(point, false);
        assertThatThrownBy(() -> quote(buyer)).hasMessageContaining("已停用");
        meetupService.setEnabled(point, true);
        item.setNegotiable(false); itemRepo.save(item);
        assertThatThrownBy(() -> quote(buyer)).isInstanceOf(BusinessException.class);
        item.setNegotiable(true); item.setStatus(ItemStatus.OFF_SHELF); itemRepo.save(item);
        assertThatThrownBy(() -> quote(buyer)).isInstanceOf(BusinessException.class);
        assertThat(offerRepo.count()).isZero();
    }

    @Test void exactDayExpiryIsLazyAndCannotBeAcceptedOrRejected() {
        PriceOffer offer = quote(buyer);
        assertThat(offer.getExpiresAt()).isEqualTo(LocalDateTime.ofInstant(clock.instant(), ZoneId.of("Asia/Shanghai")).plusHours(24));
        clock.now = clock.now.plus(Duration.ofHours(24));
        assertThatThrownBy(() -> offers.accept(seller.getId(), offer.getId())).hasMessageContaining("过期");
        assertThat(reload(offer).getStatus()).isEqualTo(PriceOffer.Status.EXPIRED);
        assertThatThrownBy(() -> offers.reject(seller.getId(), offer.getId())).isInstanceOf(BusinessException.class);
        assertThat(orderRepo.count()).isZero();
        PriceOffer second = quote(other);
        clock.now = clock.now.plus(Duration.ofHours(24));
        assertThat(offers.mine(other.getId(), "buy")).extracting(PriceOffer::getStatus).containsOnly(PriceOffer.Status.EXPIRED);
        assertThat(reload(second).getStatus()).isEqualTo(PriceOffer.Status.EXPIRED);
    }

    @Test void acceptanceUsesOfferedPriceAndNeverResurrectsAfterCancel() {
        PriceOffer offer = quote(buyer), competitor = quote(other);
        TradeOrder order = offers.accept(seller.getId(), offer.getId());
        assertThat(order.getStatus()).isEqualTo(OrderStatus.PENDING_PAYMENT);
        assertThat(order.getAmount()).isEqualByComparingTo("12.34");
        assertThat(order.getMeetupPointId()).isEqualTo(point);
        assertThat(reload(offer).getOrder().getId()).isEqualTo(order.getId());
        assertThat(reload(offer).getStatus()).isEqualTo(PriceOffer.Status.ACCEPTED);
        assertThat(reload(competitor).getStatus()).isEqualTo(PriceOffer.Status.EXPIRED);
        orderService.cancel(buyer.getId(), order.getId());
        assertThatThrownBy(() -> offers.accept(seller.getId(), offer.getId())).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> offers.accept(seller.getId(), competitor.getId())).isInstanceOf(BusinessException.class);
        assertThat(orderRepo.count()).isEqualTo(1);
        assertThat(statusOf(item.getId())).isEqualTo(ItemStatus.ON_SALE);
    }

    @Test void regularPlacementAlsoPermanentlyExpiresQuotes() {
        PriceOffer offer = quote(buyer);
        TradeOrder order = orderService.place(other.getId(), item.getId(), point, null);
        assertThat(order.getAmount()).isEqualByComparingTo("20");
        orderService.cancel(other.getId(), order.getId());
        assertThat(reload(offer).getStatus()).isEqualTo(PriceOffer.Status.EXPIRED);
        assertThatThrownBy(() -> offers.accept(seller.getId(), offer.getId())).isInstanceOf(BusinessException.class);
    }

    @Test void rejectionAndPermissionAreTerminal() {
        PriceOffer offer = quote(buyer);
        assertThatThrownBy(() -> offers.accept(other.getId(), offer.getId())).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> offers.reject(buyer.getId(), offer.getId())).isInstanceOf(BusinessException.class);
        offers.reject(seller.getId(), offer.getId());
        assertThat(reload(offer).getStatus()).isEqualTo(PriceOffer.Status.REJECTED);
        assertThatThrownBy(() -> offers.accept(seller.getId(), offer.getId())).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> offers.reject(seller.getId(), offer.getId())).isInstanceOf(BusinessException.class);
    }

    @Test void apiVisibilityValidationSellerViewAndRepeatedAcceptance() throws Exception {
        PriceOffer own = quote(buyer); quote(other);
        mvc.perform(get("/api/items/{id}/offers", item.getId()).with(user(new AppUserDetails(buyer))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].buyerNickname").value(buyer.getNickname()))
                .andExpect(jsonPath("$[0].meetupPointId").value(point));
        mvc.perform(get("/api/items/{id}/offers", item.getId()).with(user(new AppUserDetails(seller))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2));
        mvc.perform(get("/api/my/offers?tab=sell").with(user(new AppUserDetails(seller))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2));
        mvc.perform(post("/api/items/{id}/offers", item.getId()).with(csrf()).with(user(new AppUserDetails(buyer)))
                        .contentType("application/json").content("{\"amount\":1.234,\"meetupPointId\":" + point + "}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/items/{id}/offers", item.getId()).with(csrf()).with(user(new AppUserDetails(buyer)))
                        .contentType("application/json").content("{\"amount\":11.11,\"meetupPointId\":" + point + "}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.amount").value(11.11))
                .andExpect(jsonPath("$.status").value("PENDING"));
        mvc.perform(get("/api/my/offers?tab=buy").with(user(new AppUserDetails(buyer))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2));
        mvc.perform(post("/api/offers/{id}/accept", own.getId()).with(csrf()).with(user(new AppUserDetails(seller))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.amount").value(12.34))
                .andExpect(jsonPath("$.counterpart").value(buyer.getNickname()))
                .andExpect(jsonPath("$.status.code").value("PENDING_PAYMENT"));
        mvc.perform(post("/api/offers/{id}/accept", own.getId()).with(csrf()).with(user(new AppUserDetails(seller))))
                .andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("select count(*) from notifications where type='SYSTEM'", Long.class)).isPositive();
        assertThat(jdbc.queryForObject("select count(*) from messages where kind='SYSTEM'", Long.class)).isPositive();
    }

    @Test void rejectEndpointIsSellerOnlyAndTerminal() throws Exception {
        PriceOffer offer = quote(buyer);
        mvc.perform(post("/api/offers/{id}/reject", offer.getId()).with(csrf()).with(user(new AppUserDetails(other))))
                .andExpect(status().isConflict());
        mvc.perform(post("/api/offers/{id}/reject", offer.getId()).with(csrf()).with(user(new AppUserDetails(seller))))
                .andExpect(status().isOk()).andExpect(content().string(""));
        mvc.perform(post("/api/offers/{id}/accept", offer.getId()).with(csrf()).with(user(new AppUserDetails(seller))))
                .andExpect(status().isConflict());
        assertThat(reload(offer).getStatus()).isEqualTo(PriceOffer.Status.REJECTED);
    }

    @Test void cancellationRacesRepeatedAcceptanceWithoutResurrection() throws Exception {
        PriceOffer offer = quote(buyer);
        TradeOrder order = offers.accept(seller.getId(), offer.getId());
        race(() -> {
            orderService.cancel(buyer.getId(), order.getId());
            return order;
        }, () -> offers.accept(seller.getId(), offer.getId()));
        assertThat(orderRepo.count()).isEqualTo(1);
        assertThat(orderRepo.findById(order.getId()).orElseThrow().getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(reload(offer).getStatus()).isEqualTo(PriceOffer.Status.ACCEPTED);
        assertThat(statusOf(item.getId())).isEqualTo(ItemStatus.ON_SALE);
    }

    @Test void concurrentAcceptanceOfSameQuoteCreatesOneOrder() throws Exception {
        PriceOffer offer = quote(buyer);
        race(() -> offers.accept(seller.getId(), offer.getId()), () -> offers.accept(seller.getId(), offer.getId()));
        assertThat(orderRepo.count()).isEqualTo(1);
        assertThat(reload(offer).getStatus()).isEqualTo(PriceOffer.Status.ACCEPTED);
    }

    @Test void competingQuotesAndRegularPlacementHaveOneWinner() throws Exception {
        PriceOffer first = quote(buyer), second = quote(other);
        race(() -> offers.accept(seller.getId(), first.getId()), () -> offers.accept(seller.getId(), second.getId()));
        assertThat(orderRepo.count()).isEqualTo(1);
        assertThat(offerRepo.findAll()).extracting(PriceOffer::getStatus)
                .containsExactlyInAnyOrder(PriceOffer.Status.ACCEPTED, PriceOffer.Status.EXPIRED);
    }
    @Test void disabledMeetupCannotCreateOrderOrConsumeQuote() {
        PriceOffer offer = quote(buyer);
        meetupService.setEnabled(point, false);
        assertThatThrownBy(() -> offers.accept(seller.getId(), offer.getId())).hasMessageContaining("已停用");
        assertThat(orderRepo.count()).isZero();
        assertThat(statusOf(item.getId())).isEqualTo(ItemStatus.ON_SALE);
        assertThat(reload(offer).getStatus()).isEqualTo(PriceOffer.Status.PENDING);
        meetupService.setEnabled(point, true);
        assertThat(offers.accept(seller.getId(), offer.getId()).getAmount()).isEqualByComparingTo("12.34");
    }


    @Test void quoteAcceptanceRacesRegularPlacement() throws Exception {
        PriceOffer offer = quote(buyer);
        race(() -> offers.accept(seller.getId(), offer.getId()),
                () -> orderService.place(other.getId(), item.getId(), point, null));
        assertThat(orderRepo.count()).isEqualTo(1);
        assertThat(statusOf(item.getId())).isEqualTo(ItemStatus.LOCKED);
    }

    private void race(Supplier<TradeOrder> first, Supplier<TradeOrder> second) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<Boolean> a = pool.submit(() -> attempt(start, first));
            Future<Boolean> b = pool.submit(() -> attempt(start, second));
            start.countDown();
            assertThat(new Boolean[]{a.get(15, TimeUnit.SECONDS), b.get(15, TimeUnit.SECONDS)})
                    .containsExactlyInAnyOrder(true, false);
        } finally { pool.shutdownNow(); }
    }
    private boolean attempt(CountDownLatch start, Supplier<TradeOrder> action) throws Exception {
        start.await();
        try { action.get(); return true; }
        catch (BusinessException expected) { return false; }
    }
}
