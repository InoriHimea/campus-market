package com.campus.market;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.campus.market.config.AppUserDetails;
import com.campus.market.domain.Item;
import com.campus.market.domain.ItemStatus;
import com.campus.market.domain.User;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

class WebErrorHandlingTest extends AbstractIntegrationTest {

    @Autowired MockMvc mvc;

    @Test
    @DisplayName("HTTP 层：卖家下单购买自己的商品 -> 409 JSON 带提示，商品仍在售、无订单")
    void ownItemPurchaseOverHttpIsRejected() throws Exception {
        User seller = newUser("seller");
        Item item = onSaleItem(seller, newCategory("杂项"), "自己的商品", "10");

        mvc.perform(post("/api/items/" + item.getId() + "/orders").with(csrf()).with(user(new AppUserDetails(seller)))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"meetupPointId\":1}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("不能购买自己")));
        org.assertj.core.api.Assertions.assertThat(statusOf(item.getId())).isEqualTo(ItemStatus.ON_SALE);
        org.assertj.core.api.Assertions.assertThat(orderRepo.count()).isZero();
    }

    @Test
    @DisplayName("下单缺少面交点是 400 校验错误并指出字段，而不是 500")
    void missingMeetupPointIsValidationError() throws Exception {
        User seller = newUser("seller");
        User buyer = newUser("buyer");
        Item item = onSaleItem(seller, newCategory("杂项"), "商品", "10");

        mvc.perform(post("/api/items/" + item.getId() + "/orders").with(csrf()).with(user(new AppUserDetails(buyer)))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.meetupPointId").exists());
        mvc.perform(post("/api/items/" + item.getId() + "/orders").with(csrf()).with(user(new AppUserDetails(buyer)))
                        .contentType(MediaType.APPLICATION_JSON).content("not json"))
                .andExpect(status().isBadRequest());
        org.assertj.core.api.Assertions.assertThat(orderRepo.count()).isZero();
    }
}
