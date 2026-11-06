package com.campus.market;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.campus.market.config.AppUserDetails;
import com.campus.market.domain.*;
import com.campus.market.service.ModerationService;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

class ReviewVisibilityTest extends AbstractIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired ModerationService moderation;
    private record Fixture(User admin, User seller, User buyer, User outsider, TradeOrder order) {}

    private Fixture fixture(boolean complete) {
        User admin = newAdmin("reviewadmin"), seller = newUser("reviewseller"), buyer = newUser("reviewbuyer"), outsider = newUser("reviewother");
        TradeOrder o = place(buyer.getId(), onSaleItem(seller, newCategory("评价"), "教材", "20").getId());
        if (complete) { orderService.pay(buyer.getId(), o.getId()); orderService.confirm(buyer.getId(), o.getId()); }
        return new Fixture(admin, seller, buyer, outsider, o);
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder review(Fixture f, User author, String content) {
        return post("/api/orders/" + f.order.getId() + "/reviews").with(user(new AppUserDetails(author))).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"rating\":5,\"tags\":[\"守时\"],\"content\":\"" + content + "\"}");
    }

    private void visible(Fixture f, User viewer, int count) throws Exception {
        var request = get("/api/orders/" + f.order.getId() + "/reviews").with(user(new AppUserDetails(viewer)));
        mvc.perform(request).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(count));
    }

    @Test void onlyCompletedOrderParticipantsMaySubmitOrInspectOrderReviews() throws Exception {
        Fixture f = fixture(false);
        mvc.perform(review(f, f.buyer, "未完成")).andExpect(status().is4xxClientError());
        orderService.pay(f.buyer.getId(), f.order.getId()); orderService.confirm(f.buyer.getId(), f.order.getId());
        mvc.perform(review(f, f.outsider, "冒充评价")).andExpect(status().isForbidden());
        mvc.perform(get("/api/orders/" + f.order.getId() + "/reviews").with(user(new AppUserDetails(f.outsider)))).andExpect(status().isForbidden());
        mvc.perform(review(f, f.buyer, "交易顺利")).andExpect(status().isCreated());
        visible(f, f.buyer, 1); visible(f, f.seller, 0);
        mvc.perform(get("/api/users/" + f.seller.getId() + "/reviews")).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(review(f, f.seller, "买家守时")).andExpect(status().isCreated());
        visible(f, f.buyer, 2); visible(f, f.seller, 2);
        mvc.perform(get("/api/users/" + f.seller.getId() + "/reviews")).andExpect(jsonPath("$[0].content").value("交易顺利"));
    }

    @Test void unilateralReviewUnlocksAfterSevenDaysButNotBefore() throws Exception {
        Fixture f = fixture(true);
        mvc.perform(review(f, f.buyer, "七天后公开")).andExpect(status().isCreated());
        jdbc.update("update reviews set created_at=(current_timestamp at time zone 'Asia/Shanghai')-interval '7 days'+interval '1 minute' where order_id=?", f.order.getId());
        visible(f, f.seller, 0);
        mvc.perform(get("/api/users/" + f.seller.getId() + "/reviews")).andExpect(jsonPath("$.length()").value(0));
        jdbc.update("update reviews set created_at=(current_timestamp at time zone 'Asia/Shanghai')-interval '7 days'-interval '1 minute' where order_id=?", f.order.getId());
        visible(f, f.seller, 1);
        mvc.perform(get("/api/users/" + f.seller.getId() + "/reviews")).andExpect(jsonPath("$.length()").value(1));
    }

    @Test void doubleBlindTimeGateNeverBypassesManualModeration() throws Exception {
        Fixture f = fixture(true);
        mvc.perform(review(f, f.buyer, "提供发票")).andExpect(status().isCreated());
        mvc.perform(review(f, f.seller, "交易顺利")).andExpect(status().isCreated());
        visible(f, f.buyer, 2); visible(f, f.seller, 1);
        jdbc.update("update reviews set created_at=(current_timestamp at time zone 'Asia/Shanghai')-interval '8 days' where order_id=?", f.order.getId());
        mvc.perform(get("/api/users/" + f.seller.getId() + "/reviews")).andExpect(jsonPath("$.length()").value(0));
        Long queue = jdbc.queryForObject("select id from review_queue where target_type='REVIEW'", Long.class);
        moderation.decide(f.admin.getId(), queue, true, "正常交易评价");
        visible(f, f.seller, 2);
        mvc.perform(get("/api/users/" + f.seller.getId() + "/reviews")).andExpect(jsonPath("$[0].content").value("提供发票"));
    }

    @Test void concurrentDuplicateSubmissionsCommitExactlyOneReview() throws Exception {
        Fixture f = fixture(true);
        ExecutorService pool = Executors.newFixedThreadPool(2); CountDownLatch go = new CountDownLatch(1);
        try {
            Callable<Integer> submit = () -> { go.await(); return mvc.perform(review(f, f.buyer, "并发评价")).andReturn().getResponse().getStatus(); };
            Future<Integer> a = pool.submit(submit), b = pool.submit(submit); go.countDown();
            assertThat(java.util.List.of(a.get(20, TimeUnit.SECONDS), b.get(20, TimeUnit.SECONDS))).containsExactlyInAnyOrder(201, 409);
        } finally { pool.shutdownNow(); }
        assertThat(jdbc.queryForObject("select count(*) from reviews where order_id=? and from_user_id=?", Long.class, f.order.getId(), f.buyer.getId())).isEqualTo(1);
    }
}
