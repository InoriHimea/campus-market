package com.campus.market;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.assertj.core.api.Assertions.assertThat;

import com.campus.market.config.AppUserDetails;
import com.campus.market.domain.Item;
import com.campus.market.domain.ItemStatus;
import com.campus.market.domain.User;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;

class AccessControlTest extends AbstractIntegrationTest {

    @Autowired MockMvc mvc;

    @Test
    @DisplayName("未登录访问需要登录的接口返回 401（不是重定向），公开目录接口可访问")
    void anonymousGets401OnProtectedAndCanBrowsePublic() throws Exception {
        for (String path : new String[]{"/api/admin/dashboard", "/api/admin/items/pending", "/api/admin/users",
                "/api/my/orders", "/api/my/items", "/api/my/favorites", "/api/auth/me"}) {
            mvc.perform(get(path)).andExpect(status().isUnauthorized());
        }
        for (String path : new String[]{"/api/items", "/api/categories", "/api/announcements", "/api/meetup-points"}) {
            mvc.perform(get(path)).andExpect(status().isOk());
        }
    }

    @Test
    @DisplayName("普通用户访问管理接口返回 403；管理员返回 200")
    void normalUserForbiddenFromAdminApi() throws Exception {
        User normal = newUser("normal");
        User admin = newAdmin("boss");
        for (String path : new String[]{"/api/admin/dashboard", "/api/admin/items/pending", "/api/admin/users",
                "/api/admin/audit", "/api/admin/ledger", "/api/admin/meetup-points", "/api/admin/announcements"}) {
            mvc.perform(get(path).with(user(new AppUserDetails(normal)))).andExpect(status().isForbidden());
            mvc.perform(get(path).with(user(new AppUserDetails(admin)))).andExpect(status().isOk());
        }
    }

    @Test
    @DisplayName("普通用户不能通过 POST 审核商品或禁用用户，数据保持不变")
    void normalUserCannotPostAdminActions() throws Exception {
        User seller = newUser("seller");
        User normal = newUser("normal");
        var cat = newCategory("杂项");
        Item it = new Item();
        it.setSeller(seller); it.setCategory(cat); it.setTitle("待审"); it.setDescription("d");
        it.setPrice(new java.math.BigDecimal("10")); it.setCondition(com.campus.market.domain.ItemCondition.GOOD);
        it = itemRepo.save(it);

        mvc.perform(post("/api/admin/items/" + it.getId() + "/approve").with(csrf()).with(user(new AppUserDetails(normal))))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/admin/users/" + seller.getId() + "/disable").with(csrf()).with(user(new AppUserDetails(normal))))
                .andExpect(status().isForbidden());

        assertThat(statusOf(it.getId())).isEqualTo(ItemStatus.PENDING);
        assertThat(userRepo.findById(seller.getId()).orElseThrow().isEnabled()).isTrue();
    }

    @Test
    @DisplayName("缺少 CSRF 令牌的写请求被拒绝(403)，带令牌则进入业务逻辑")
    void csrfRequired() throws Exception {
        User normal = newUser("normal");
        mvc.perform(post("/api/items/1/favorite").with(user(new AppUserDetails(normal)))).andExpect(status().isForbidden());
        mvc.perform(post("/api/items/1/favorite").with(csrf()).with(user(new AppUserDetails(normal))))
                .andExpect(status().isConflict()); // 商品不存在 -> 业务异常 409，说明已通过 CSRF 校验
    }

    @Test
    @DisplayName("非公开状态(待审核)的商品详情对陌生人返回 404，卖家本人与管理员可见")
    void pendingItemHiddenFromStrangers() throws Exception {
        User seller = newUser("seller");
        User stranger = newUser("stranger");
        User admin = newAdmin("boss");
        var cat = newCategory("杂项");
        Item it = new Item();
        it.setSeller(seller); it.setCategory(cat); it.setTitle("待审"); it.setDescription("d");
        it.setPrice(new java.math.BigDecimal("10")); it.setCondition(com.campus.market.domain.ItemCondition.GOOD);
        it = itemRepo.save(it);

        mvc.perform(get("/api/items/" + it.getId())).andExpect(status().isNotFound());
        mvc.perform(get("/api/items/" + it.getId()).with(user(new AppUserDetails(stranger)))).andExpect(status().isNotFound());
        mvc.perform(get("/api/items/" + it.getId() + "/comments").with(user(new AppUserDetails(stranger)))).andExpect(status().isNotFound());
        mvc.perform(get("/api/items/" + it.getId()).with(user(new AppUserDetails(seller)))).andExpect(status().isOk())
                .andExpect(jsonPath("$.owner").value(true));
        mvc.perform(get("/api/items/" + it.getId()).with(user(new AppUserDetails(admin)))).andExpect(status().isOk());
    }

    @Test
    @DisplayName("响应不泄露敏感字段：用户信息接口没有密码哈希，订单接口没有核销码哈希")
    void responsesDoNotLeakSecrets() throws Exception {
        User seller = newUser("seller");
        User buyer = newUser("buyer");
        Item item = onSaleItem(seller, newCategory("杂项"), "商品", "10");
        var o = place(buyer.getId(), item.getId());
        orderService.pay(buyer.getId(), o.getId());
        orderService.issueVerifyCode(buyer.getId(), o.getId());

        String me = mvc.perform(get("/api/auth/me").with(user(new AppUserDetails(buyer)))).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(me).doesNotContain("password").doesNotContain("$2");
        String orders = mvc.perform(get("/api/my/orders").with(user(new AppUserDetails(buyer)))).andExpect(status().isOk())
                .andExpect(jsonPath("$.orders[0].hasVerifyCode").value(true))
                .andReturn().getResponse().getContentAsString();
        assertThat(orders).doesNotContain("verifyCodeHash").doesNotContain("verify_code_hash").doesNotContain("passwordHash");
    }
}
