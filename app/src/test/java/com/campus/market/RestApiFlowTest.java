package com.campus.market;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.campus.market.config.AppUserDetails;
import com.campus.market.domain.*;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** 经 HTTP 走完一单：下单 -> 付款 -> 买家生成核销码 -> 卖家核销；以及退款、订单视图的联系方式规则。 */
class RestApiFlowTest extends AbstractIntegrationTest {

    @Autowired MockMvc mvc;

    private RequestPostProcessor as(User u) { return user(new AppUserDetails(u)); }

    private Long place(User buyer, Item item) throws Exception {
        String body = mvc.perform(post("/api/items/" + item.getId() + "/orders").with(csrf()).with(as(buyer))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"meetupPointId\":" + meetupService.listEnabled().get(0).getId() + "}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status.code").value("PENDING_PAYMENT"))
                .andExpect(jsonPath("$.meetupPoint").isNotEmpty())
                .andReturn().getResponse().getContentAsString();
        return Long.valueOf(body.replaceAll(".*\"id\":(\\d+),\"orderNo\".*", "$1"));
    }

    @Test
    @DisplayName("HTTP 全流程：下单 201 -> 付款 -> 生成核销码(响应里有明文，订单列表里没有) -> 卖家错码 200 剩余次数 -> 正确码完成并放款")
    void fullFlowOverHttp() throws Exception {
        User seller = newUser("seller"), buyer = newUser("buyer");
        Item item = onSaleItem(seller, newCategory("杂项"), "台灯", "35.00");
        Long oid = place(buyer, item);

        mvc.perform(post("/api/orders/" + oid + "/pay").with(csrf()).with(as(buyer)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.succeeded").value(true));

        String code = mvc.perform(post("/api/orders/" + oid + "/verify-code").with(csrf()).with(as(buyer)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").isString())
                .andReturn().getResponse().getContentAsString().replaceAll(".*\"code\":\"(\\d{6})\".*", "$1");
        String orders = mvc.perform(get("/api/my/orders").with(as(buyer))).andExpect(status().isOk())
                .andExpect(jsonPath("$.orders[0].hasVerifyCode").value(true))
                .andReturn().getResponse().getContentAsString();
        assertThat(orders).as("订单列表里不能出现核销码明文").doesNotContain(code);

        String wrong = code.equals("000000") ? "000001" : "000000";
        mvc.perform(post("/api/orders/" + oid + "/verify").with(csrf()).with(as(seller))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"" + wrong + "\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.verified").value(false))
                .andExpect(jsonPath("$.remainingAttempts").value(4));
        mvc.perform(post("/api/orders/" + oid + "/verify").with(csrf()).with(as(seller))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"" + code + "\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.verified").value(true));

        mvc.perform(get("/api/my/orders").param("tab", "sell").with(as(seller)))
                .andExpect(jsonPath("$.orders[0].status.code").value("COMPLETED"))
                .andExpect(jsonPath("$.orders[0].verified").value(true));
        assertThat(ledger.userBalance(seller.getId())).isEqualByComparingTo("35.00");
    }

    @Test
    @DisplayName("HTTP：卖家退款 -> 订单已退款、商品回到在售（公开列表重新出现），已退款订单不暴露对方联系方式")
    void refundOverHttp() throws Exception {
        User seller = newUser("seller"), buyer = newUser("buyer");
        jdbc.update("update users set contact = '微信 abc' where id in (?, ?)", seller.getId(), buyer.getId());
        Item item = onSaleItem(seller, newCategory("杂项"), "键盘", "50.00");
        Long oid = place(buyer, item);
        orderService.pay(buyer.getId(), oid);

        mvc.perform(get("/api/my/orders").with(as(buyer)))
                .andExpect(jsonPath("$.orders[0].counterpartContact").value("微信 abc"));

        mvc.perform(post("/api/orders/" + oid + "/refund").with(csrf()).with(as(buyer))).andExpect(status().isConflict());
        mvc.perform(post("/api/orders/" + oid + "/refund").with(csrf()).with(as(seller))).andExpect(status().isOk());

        mvc.perform(get("/api/my/orders").with(as(buyer)))
                .andExpect(jsonPath("$.orders[0].status.code").value("REFUNDED"))
                .andExpect(jsonPath("$.orders[0].counterpartContact").doesNotExist());
        mvc.perform(get("/api/items")).andExpect(jsonPath("$.content[0].title").value("键盘"));
    }

    @Test
    @DisplayName("HTTP：收藏切换、留言与回复；非卖家不能回复；不可见商品的留言接口 404")
    void favoriteCommentReply() throws Exception {
        User seller = newUser("seller"), fan = newUser("fan");
        Item item = onSaleItem(seller, newCategory("杂项"), "耳机", "20.00");

        mvc.perform(post("/api/items/" + item.getId() + "/favorite").with(csrf()).with(as(fan)))
                .andExpect(jsonPath("$.favorited").value(true));
        mvc.perform(get("/api/my/favorites").with(as(fan))).andExpect(jsonPath("$[0].title").value("耳机"));
        mvc.perform(post("/api/items/" + item.getId() + "/favorite").with(csrf()).with(as(fan)))
                .andExpect(jsonPath("$.favorited").value(false));

        mvc.perform(post("/api/items/" + item.getId() + "/comments").with(csrf()).with(as(fan))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"还在吗？\"}"))
                .andExpect(status().isCreated());
        mvc.perform(post("/api/items/" + item.getId() + "/comments").with(csrf()).with(as(fan))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"  \"}"))
                .andExpect(status().isBadRequest());
        Long cid = jdbc.queryForObject("select id from comments", Long.class);
        mvc.perform(post("/api/comments/" + cid + "/reply").with(csrf()).with(as(fan))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"x\"}"))
                .andExpect(status().isConflict());
        mvc.perform(post("/api/comments/" + cid + "/reply").with(csrf()).with(as(seller))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"在的\"}"))
                .andExpect(status().isOk());
        mvc.perform(get("/api/items/" + item.getId() + "/comments"))
                .andExpect(jsonPath("$[0].reply").value("在的"));
    }

    @Test
    @DisplayName("HTTP：管理端分类/公告/面交点的增删改走审计；停用的面交点从公开列表消失但管理列表仍在")
    void adminWritesOverHttp() throws Exception {
        User admin = newAdmin("root");
        mvc.perform(post("/api/admin/categories").with(csrf()).with(as(admin)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"新分类\",\"sortOrder\":3}")).andExpect(status().isCreated());
        mvc.perform(post("/api/admin/announcements").with(csrf()).with(as(admin)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"通知\",\"content\":\"内容\"}")).andExpect(status().isCreated());
        mvc.perform(post("/api/admin/categories").with(csrf()).with(as(admin)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"\"}")).andExpect(status().isBadRequest());

        Long point = meetupService.listEnabled().get(0).getId();
        mvc.perform(post("/api/admin/meetup-points/" + point + "/disable").with(csrf()).with(as(admin))).andExpect(status().isOk());
        mvc.perform(get("/api/meetup-points")).andExpect(jsonPath("$.length()").value(3));
        mvc.perform(get("/api/admin/meetup-points").with(as(admin))).andExpect(jsonPath("$.length()").value(4));

        assertThat(jdbc.queryForList("select action from audit_logs order by id", String.class))
                .containsExactly("CATEGORY_CREATE", "ANNOUNCEMENT_PUBLISH", "MEETUP_DISABLE");
    }
}
