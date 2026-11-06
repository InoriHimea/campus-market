package com.campus.market;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.campus.market.config.AppUserDetails;
import com.campus.market.domain.*;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;

class AuditLogTest extends AbstractIntegrationTest {

    @Autowired MockMvc mvc;

    private Item pendingItem(User seller, Category cat, String title) {
        Item it = new Item();
        it.setSeller(seller);
        it.setCategory(cat);
        it.setTitle(title);
        it.setDescription("d");
        it.setPrice(new BigDecimal("9.90"));
        it.setCondition(ItemCondition.GOOD);
        return itemRepo.save(it);
    }

    private List<Map<String, Object>> audits() {
        return jdbc.queryForList("select * from audit_logs order by id");
    }

    @Test
    @DisplayName("管理员审核通过/驳回/禁用用户/分类增删改/公告增删，每个操作恰好产生一条审计，记录操作人、动作和对象")
    void everyAdminWriteIsAudited() {
        User admin = newAdmin("root");
        User seller = newUser("seller");
        Category cat = newCategory("杂项");
        Item a = pendingItem(seller, cat, "待通过");
        Item b = pendingItem(seller, cat, "待驳回");

        adminOps.approveItem(admin.getId(), a.getId());
        adminOps.rejectItem(admin.getId(), b.getId(), "描述不清");
        adminOps.setUserEnabled(admin.getId(), seller.getId(), false);
        adminOps.setUserEnabled(admin.getId(), seller.getId(), true);
        adminOps.createCategory(admin.getId(), "新分类", 5);
        Long newCatId = categoryRepo.findAll().stream().filter(c -> c.getName().equals("新分类")).findFirst().orElseThrow().getId();
        adminOps.updateCategory(admin.getId(), newCatId, "改名分类", 6);
        adminOps.deleteCategory(admin.getId(), newCatId);
        adminOps.publishAnnouncement(admin.getId(), "公告标题", "公告内容");
        Long annId = jdbc.queryForObject("select id from announcements", Long.class);
        adminOps.deleteAnnouncement(admin.getId(), annId);

        List<Map<String, Object>> rows = audits();
        assertThat(rows).extracting(r -> r.get("action")).containsExactly(
                "ITEM_APPROVE", "ITEM_REJECT", "USER_DISABLE", "USER_ENABLE", "CATEGORY_CREATE",
                "CATEGORY_UPDATE", "CATEGORY_DELETE", "ANNOUNCEMENT_PUBLISH", "ANNOUNCEMENT_DELETE");
        assertThat(rows).allSatisfy(r -> {
            assertThat(r.get("operator_id")).isEqualTo(admin.getId());
            assertThat(r.get("operator_name")).isEqualTo("root");
        });
        assertThat(rows.get(1).get("detail").toString()).contains("待驳回").contains("描述不清");
        assertThat(rows.get(6).get("detail")).isEqualTo("改名分类");
    }

    @Test
    @DisplayName("业务失败时整体回滚：失败的操作不留审计，也不改变业务数据")
    void failedOperationLeavesNoAudit() {
        User admin = newAdmin("root");
        Item it = pendingItem(newUser("seller"), newCategory("杂项"), "商品");

        assertThatThrownBy(() -> adminOps.rejectItem(admin.getId(), it.getId(), "   ")).hasMessageContaining("必须填写理由");
        assertThatThrownBy(() -> adminOps.setUserEnabled(admin.getId(), admin.getId(), false)).hasMessageContaining("不能禁用管理员");
        adminOps.approveItem(admin.getId(), it.getId());
        assertThatThrownBy(() -> adminOps.approveItem(admin.getId(), it.getId())).hasMessageContaining("不在待审核");

        assertThat(audits()).hasSize(1);
        assertThat(audits().get(0).get("action")).isEqualTo("ITEM_APPROVE");
    }

    @Test
    @DisplayName("审计记录在操作人账号之后被改名后仍保留操作时的用户名快照")
    void operatorNameIsSnapshot() {
        User admin = newAdmin("oldname");
        adminOps.createCategory(admin.getId(), "分类甲", 1);
        jdbc.update("update users set username = 'renamed' where id = ?", admin.getId());
        assertThat(audits().get(0).get("operator_name")).isEqualTo("oldname");
    }

    @Test
    @DisplayName("HTTP：管理员通过后台接口审核商品会写审计；普通用户访问审计接口 403；管理员能读到 ITEM_APPROVE")
    void httpAuditFlowAndAccessControl() throws Exception {
        User admin = newAdmin("root");
        User normal = newUser("normal");
        Item it = pendingItem(newUser("seller"), newCategory("杂项"), "待审商品");

        mvc.perform(post("/api/admin/items/" + it.getId() + "/approve").with(csrf()).with(user(new AppUserDetails(admin))))
                .andExpect(status().isOk());
        assertThat(audits()).hasSize(1);

        mvc.perform(get("/api/admin/audit").with(user(new AppUserDetails(normal)))).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/audit").with(user(new AppUserDetails(admin))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].action").value("ITEM_APPROVE"))
                .andExpect(jsonPath("$.content[0].operator").value("root"));
    }
}
