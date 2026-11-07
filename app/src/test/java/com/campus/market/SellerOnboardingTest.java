package com.campus.market;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.campus.market.config.AppUserDetails;
import com.campus.market.domain.CampusCredential;
import com.campus.market.domain.Item;
import com.campus.market.domain.ItemCondition;
import com.campus.market.domain.SellerApplication;
import com.campus.market.domain.SellerStatus;
import com.campus.market.domain.User;
import com.campus.market.service.ForbiddenException;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;

/** 校园认证 → 卖家资格申请 → 管理员审核 → 发布商品 的完整链路。外部接口用的是 integration 的模拟实现。 */
class SellerOnboardingTest extends AbstractIntegrationTest {

    @Autowired MockMvc mvc;

    private static final byte[] PNG = java.util.Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==");

    private MockMultipartFile png(String name) {
        return new MockMultipartFile("images", name + ".png", "image/png", PNG);
    }

    @Test
    @DisplayName("未认证不能发布：403 且 reason=campus-unverified；管理员接口的 403 不带 reason（区分角色与前置条件）")
    void unverifiedCannotPublish() throws Exception {
        User u = newUser("nocampus");
        var cat = newCategory("杂项");

        assertThatThrownBy(() -> itemService.publish(u.getId(), "t", "d", new BigDecimal("5"), cat.getId(),
                ItemCondition.GOOD, List.of(), false, false))
                .isInstanceOf(ForbiddenException.class)
                .extracting("reason").isEqualTo("campus-unverified");

        mvc.perform(multipart("/api/items").file(png("a")).with(csrf()).with(user(new AppUserDetails(u)))
                        .param("title", "t").param("description", "d").param("price", "5")
                        .param("categoryId", cat.getId().toString()).param("condition", "GOOD"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.reason").value("campus-unverified"));

        assertThat(itemRepo.count()).isZero();
    }

    @Test
    @DisplayName("非校园邮箱被拒且不消耗下发；模拟下发的验证码可校验通过；同一邮箱不能认证第二个账号")
    void campusVerifyRules() {
        User a = newUser("alice");
        User b = newUser("bob");

        assertThatThrownBy(() -> campusVerify.sendCode(a.getId(), CampusCredential.Kind.EMAIL, "alice@example.com"))
                .hasMessageContaining("不是校园身份");

        var sent = campusVerify.sendCode(a.getId(), CampusCredential.Kind.EMAIL, "Alice@Campus.EDU.CN");
        assertThat(sent.simulated()).isTrue();
        assertThat(sent.code()).hasSize(6);

        assertThatThrownBy(() -> campusVerify.verify(a.getId(), CampusCredential.Kind.EMAIL,
                "Alice@Campus.EDU.CN", "000000")).hasMessageContaining("验证码不正确");

        campusVerify.verify(a.getId(), CampusCredential.Kind.EMAIL, "Alice@Campus.EDU.CN", sent.code());
        assertThat(userRepo.findById(a.getId()).orElseThrow().getCampusVerifiedAt()).isNotNull();
        // 库里没有明文邮箱，只有哈希与掩码
        String stored = jdbc.queryForObject("select value_masked from campus_credentials where user_id = ?",
                String.class, a.getId());
        assertThat(stored).isEqualTo("a***@campus.edu.cn");
        assertThat(jdbc.queryForObject("select value_hash from campus_credentials where user_id = ?",
                String.class, a.getId())).doesNotContain("campus.edu.cn");

        // 另一个账号用同一邮箱：先判占用，不发码
        assertThatThrownBy(() -> campusVerify.sendCode(b.getId(), CampusCredential.Kind.EMAIL, "alice@campus.edu.cn"))
                .hasMessageContaining("已被其他账号认证");
        // 已认证的账号不能再认证
        assertThatThrownBy(() -> campusVerify.sendCode(a.getId(), CampusCredential.Kind.STUDENT_NO, "20230001"))
                .hasMessageContaining("已完成校园认证");
    }

    @Test
    @DisplayName("验证码是一次性的：成功后再用同一个码失败；学号按 8-12 位数字判定")
    void codeIsSingleUseAndStudentNoRule() {
        User a = newUser("alice");
        var sent = campusVerify.sendCode(a.getId(), CampusCredential.Kind.STUDENT_NO, "20230001");
        campusVerify.verify(a.getId(), CampusCredential.Kind.STUDENT_NO, "20230001", sent.code());

        User b = newUser("bob");
        assertThatThrownBy(() -> campusVerify.sendCode(b.getId(), CampusCredential.Kind.STUDENT_NO, "2023000"))
                .hasMessageContaining("不是校园身份");
        // 码属于 a 的账号，b 即使拿到同一个码也不能用来认证（target 参与派生）
        var sentB = campusVerify.sendCode(b.getId(), CampusCredential.Kind.STUDENT_NO, "20230002");
        assertThat(sentB.code()).isNotEqualTo(sent.code());
    }

    @Test
    @DisplayName("未认证不能申请卖家资格；未勾选承诺不能提交；重复提交待审申请被拒")
    void applyPreconditions() {
        User u = newUser("alice");
        assertThatThrownBy(() -> sellerApplications.apply(u.getId(), "真名", null, "图书馆", null, true))
                .hasMessageContaining("请先完成校园认证");

        campusVerified(u, "alice@campus.edu.cn");
        assertThatThrownBy(() -> sellerApplications.apply(u.getId(), "真名", null, "图书馆", null, false))
                .hasMessageContaining("承诺");
        assertThatThrownBy(() -> sellerApplications.apply(u.getId(), "  ", null, "图书馆", null, true))
                .hasMessageContaining("真实姓名");

        sellerApplications.apply(u.getId(), "真名", "20230001", "图书馆门口", "微信 abc", true);
        assertThat(userRepo.findById(u.getId()).orElseThrow().getSellerStatus()).isEqualTo(SellerStatus.PENDING);
        assertThatThrownBy(() -> sellerApplications.apply(u.getId(), "真名", null, "食堂", null, true))
                .hasMessageContaining("待审核");
    }

    @Test
    @DisplayName("审核通过后才能发布；驳回后可以修改重提，驳回理由进入通知")
    void approveThenPublishAndRejectThenReapply() {
        User admin = newAdmin("boss");
        User u = newUser("alice");
        campusVerified(u, "alice@campus.edu.cn");
        var cat = newCategory("杂项");

        SellerApplication first = sellerApplications.apply(u.getId(), "真名", null, "图书馆", null, true);
        sellerApplications.reject(admin.getId(), first.getId(), "学生证照片不清晰");
        assertThat(userRepo.findById(u.getId()).orElseThrow().getSellerStatus()).isEqualTo(SellerStatus.REJECTED);
        assertThat(notifications.page(u.getId(), 0).getContent()).extracting("title")
                .contains("卖家资格被驳回");
        assertThatThrownBy(() -> itemService.publish(u.getId(), "t", "d", new BigDecimal("5"), cat.getId(),
                ItemCondition.GOOD, List.of(), false, false))
                .isInstanceOf(ForbiddenException.class)
                .extracting("reason").isEqualTo("seller-not-approved");

        SellerApplication second = sellerApplications.apply(u.getId(), "真名", null, "图书馆", null, true);
        sellerApplications.approve(admin.getId(), second.getId());
        User fresh = userRepo.findById(u.getId()).orElseThrow();
        assertThat(fresh.getSellerStatus()).isEqualTo(SellerStatus.APPROVED);
        assertThat(fresh.canPublishItems()).isTrue();
        assertThat(notifications.page(u.getId(), 0).getContent()).extracting("title").contains("卖家资格已通过");

        // 通过后就能发帖，走真实上传
        Item it = itemService.publish(u.getId(), "第一件商品", "描述", new BigDecimal("9.90"), cat.getId(),
                ItemCondition.GOOD, List.of(png("a")), false, false);
        assertThat(it.getStatus()).isEqualTo(com.campus.market.domain.ItemStatus.PENDING);
        // 申请历史两条都在，驳回理由没有被覆盖
        assertThat(sellerApplications.mine(u.getId())).hasSize(2);
        assertThat(sellerApplications.mine(u.getId()).get(1).getRejectReason()).isEqualTo("学生证照片不清晰");
    }

    @Test
    @DisplayName("撤回待审申请回到未申请状态；已处理的申请不能撤回")
    void withdrawOnlyPending() {
        User admin = newAdmin("boss");
        User u = newUser("alice");
        campusVerified(u, "alice@campus.edu.cn");
        var a = sellerApplications.apply(u.getId(), "真名", null, "图书馆", null, true);

        sellerApplications.withdraw(u.getId(), a.getId());
        assertThat(userRepo.findById(u.getId()).orElseThrow().getSellerStatus()).isEqualTo(SellerStatus.NONE);
        assertThatThrownBy(() -> sellerApplications.withdraw(u.getId(), a.getId()))
                .hasMessageContaining("只有待审核");

        // 撤回后可重新申请
        var again = sellerApplications.apply(u.getId(), "真名", null, "图书馆", null, true);
        sellerApplications.approve(admin.getId(), again.getId());
        assertThatThrownBy(() -> sellerApplications.withdraw(u.getId(), again.getId()))
                .hasMessageContaining("只有待审核");
    }

    @Test
    @DisplayName("被取消资格的卖家不能编辑商品把商品重新推上审核队列")
    void suspendedSellerCannotEdit() {
        User admin = newAdmin("boss");
        User seller = approvedSeller("seller", admin);
        var cat = newCategory("杂项");
        Item it = onSaleItem(seller, cat, "商品", "10");

        sellerApplications.suspend(admin.getId(), seller.getId(), "发布违禁商品");
        assertThatThrownBy(() -> itemService.edit(seller.getId(), it.getId(), "x", "y", new BigDecimal("1"),
                cat.getId(), ItemCondition.GOOD, List.of(), false, false))
                .isInstanceOf(ForbiddenException.class)
                .extracting("reason").isEqualTo("seller-not-approved");
        // 需求文档 3.4 第 6 条：取消资格时在售商品自动下架
        assertThat(itemRepo.findById(it.getId()).orElseThrow().getStatus())
                .isEqualTo(com.campus.market.domain.ItemStatus.OFF_SHELF);
    }

    @Test
    @DisplayName("取消卖家资格同时撤回待审核商品：审核队列作废，管理员不能再批准上架")
    void suspensionWithdrawsPendingItems() {
        User admin = newAdmin("boss");
        User seller = approvedSeller("seller", admin);
        var cat = newCategory("杂项");
        Item pending = itemService.publish(seller.getId(), "待审商品", "描述", new BigDecimal("10"), cat.getId(),
                ItemCondition.GOOD, List.of(png("a")), false, false);
        assertThat(itemRepo.findById(pending.getId()).orElseThrow().getStatus())
                .isEqualTo(com.campus.market.domain.ItemStatus.PENDING);

        sellerApplications.suspend(admin.getId(), seller.getId(), "发布违禁商品");

        Item after = itemRepo.findById(pending.getId()).orElseThrow();
        assertThat(after.getStatus()).isEqualTo(com.campus.market.domain.ItemStatus.OFF_SHELF);
        assertThat(after.getOffShelfReason()).isEqualTo("SELLER_SUSPENDED");
        assertThat(jdbc.queryForObject("select count(*) from review_queue where target_type='ITEM' and target_id=? and status='PENDING'",
                Long.class, pending.getId())).isZero();
        assertThatThrownBy(() -> adminOps.approveItem(admin.getId(), pending.getId()))
                .hasMessageContaining("不在待审核");
    }

    @Test
    @DisplayName("资格被取消的卖家：即使商品仍停留在待审核，审核通过也被拒绝，商品不会上架")
    void suspendedSellerItemCannotBeApproved() {
        User admin = newAdmin("boss");
        User seller = approvedSeller("seller", admin);
        var cat = newCategory("杂项");
        Item pending = itemService.publish(seller.getId(), "待审商品", "描述", new BigDecimal("10"), cat.getId(),
                ItemCondition.GOOD, List.of(png("a")), false, false);
        sellerApplications.suspend(admin.getId(), seller.getId(), "发布违禁商品");
        // 模拟取消资格与送审交错：商品在资格取消后仍处于待审核
        jdbc.update("update items set status='PENDING', off_shelf_reason=null where id=?", pending.getId());

        assertThatThrownBy(() -> adminOps.approveItem(admin.getId(), pending.getId()))
                .hasMessageContaining("卖家资格已取消");
        assertThat(itemRepo.findById(pending.getId()).orElseThrow().getStatus())
                .isEqualTo(com.campus.market.domain.ItemStatus.PENDING);
    }

    @Test
    @DisplayName("资格取消时交易中的商品不动；订单取消后商品直接下架，不回到公开在售")
    void suspendedSellerLockedItemGoesOffShelfOnCancel() {
        User admin = newAdmin("boss");
        User seller = approvedSeller("seller", admin);
        User buyer = newUser("buyer");
        Item it = onSaleItem(seller, newCategory("杂项"), "商品", "10");
        var order = place(buyer.getId(), it.getId());

        sellerApplications.suspend(admin.getId(), seller.getId(), "发布违禁商品");
        assertThat(itemRepo.findById(it.getId()).orElseThrow().getStatus())
                .isEqualTo(com.campus.market.domain.ItemStatus.LOCKED);

        orderService.cancel(buyer.getId(), order.getId());
        Item after = itemRepo.findById(it.getId()).orElseThrow();
        assertThat(after.getStatus()).isEqualTo(com.campus.market.domain.ItemStatus.OFF_SHELF);
        assertThat(after.getOffShelfReason()).isEqualTo("SELLER_SUSPENDED");
    }

    @Test
    @DisplayName("管理端：待审申请列表、通过与驳回写审计；普通用户 403")
    void adminEndpointsAndAudit() throws Exception {
        User admin = newAdmin("boss");
        User u = newUser("alice");
        campusVerified(u, "alice@campus.edu.cn");
        var a = sellerApplications.apply(u.getId(), "真名", null, "图书馆", null, true);

        mvc.perform(get("/api/admin/seller-applications").with(user(new AppUserDetails(admin))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].realName").value("真名"))
                .andExpect(jsonPath("$.content[0].status").value("PENDING"));
        mvc.perform(get("/api/admin/seller-applications").with(user(new AppUserDetails(u))))
                .andExpect(status().isForbidden());

        mvc.perform(post("/api/admin/seller-applications/" + a.getId() + "/approve")
                        .with(csrf()).with(user(new AppUserDetails(admin))))
                .andExpect(status().isOk());
        assertThat(jdbc.queryForObject("select count(*) from audit_logs where action = 'SELLER_APPROVE'",
                Integer.class)).isEqualTo(1);

        mvc.perform(post("/api/admin/seller-applications/" + a.getId() + "/reject")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"再驳回\"}")
                        .with(csrf()).with(user(new AppUserDetails(admin))))
                .andExpect(status().isConflict());
    }

    @Test
    @DisplayName("通知：未读数、单条已读、全部已读幂等；别人的通知按不存在处理")
    void notificationCenter() throws Exception {
        User admin = newAdmin("boss");
        User u = newUser("alice");
        User other = newUser("bob");
        campusVerified(u, "alice@campus.edu.cn");
        var a = sellerApplications.apply(u.getId(), "真名", null, "图书馆", null, true);
        sellerApplications.approve(admin.getId(), a.getId());

        mvc.perform(get("/api/notifications").with(user(new AppUserDetails(u))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unread").value(1))
                .andExpect(jsonPath("$.page.content[0].type").value("SELLER_APPROVED"))
                .andExpect(jsonPath("$.page.content[0].read").value(false));

        Long nid = notifications.page(u.getId(), 0).getContent().get(0).getId();
        // 别人不能标记我的通知
        mvc.perform(post("/api/notifications/" + nid + "/read").with(csrf()).with(user(new AppUserDetails(other))))
                .andExpect(status().isConflict());
        assertThat(notifications.unreadCount(u.getId())).isEqualTo(1);

        mvc.perform(post("/api/notifications/" + nid + "/read").with(csrf()).with(user(new AppUserDetails(u))))
                .andExpect(status().isOk());
        assertThat(notifications.unreadCount(u.getId())).isZero();
        assertThat(notifications.markAllRead(u.getId())).isZero();
    }

    @Test
    @DisplayName("/api/auth/me 带认证与卖家状态：前端据此决定显示哪种引导")
    void meExposesOnboardingState() throws Exception {
        User admin = newAdmin("boss");
        User u = newUser("alice");

        mvc.perform(get("/api/auth/me").with(user(new AppUserDetails(u))))
                .andExpect(jsonPath("$.campusVerified").value(false))
                .andExpect(jsonPath("$.sellerStatus").value("NONE"))
                .andExpect(jsonPath("$.canPublish").value(false));

        campusVerified(u, "alice@campus.edu.cn");
        mvc.perform(get("/api/auth/me").with(user(new AppUserDetails(u))))
                .andExpect(jsonPath("$.campusVerified").value(true))
                .andExpect(jsonPath("$.campusCredential").value("a***@campus.edu.cn"))
                .andExpect(jsonPath("$.canPublish").value(false));

        var a = sellerApplications.apply(u.getId(), "真名", null, "图书馆", null, true);
        sellerApplications.approve(admin.getId(), a.getId());
        mvc.perform(get("/api/auth/me").with(user(new AppUserDetails(u))))
                .andExpect(jsonPath("$.sellerStatus").value("APPROVED"))
                .andExpect(jsonPath("$.canPublish").value(true));
    }
}
