package com.campus.market;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.campus.market.config.AppUserDetails;
import com.campus.market.domain.*;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;

class ItemFlowTest extends AbstractIntegrationTest {

    @Autowired MockMvc mvc;

    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0};

    private MockMultipartFile png(String name) {
        return new MockMultipartFile("images", name + ".png", "image/png", PNG);
    }

    @Test
    @DisplayName("发布(上传图片)→待审核且首页不可见→管理员通过→在售且首页列表可见")
    void publishApproveVisible() throws Exception {
        User admin = newAdmin("boss");
        User seller = approvedSeller("seller", admin);
        Category cat = newCategory("教材书籍");

        mvc.perform(multipart("/api/items").file(png("a")).file(png("b")).with(csrf()).with(user(new AppUserDetails(seller)))
                        .param("title", "线性代数教材").param("description", "九成新").param("price", "18.50")
                        .param("categoryId", cat.getId().toString()).param("condition", "LIKE_NEW"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.status.code").value("PENDING"));

        Item item = itemRepo.findBySellerIdOrderByCreatedAtDesc(seller.getId()).get(0);
        assertThat(item.getStatus()).isEqualTo(ItemStatus.PENDING);
        assertThat(item.getImages()).hasSize(2);
        assertThat(item.getPrice()).isEqualByComparingTo("18.50");
        // 待审核时首页看不到
        assertThat(itemService.search(null, null, null, null, null, 0).getContent()).isEmpty();
        mvc.perform(get("/api/items")).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));

        itemService.approve(item.getId());

        assertThat(statusOf(item.getId())).isEqualTo(ItemStatus.ON_SALE);
        Page<Item> page = itemService.search(null, null, null, null, null, 0);
        assertThat(page.getContent()).extracting(Item::getTitle).containsExactly("线性代数教材");
        mvc.perform(get("/api/items")).andExpect(status().isOk()).andExpect(jsonPath("$.content[0].title").value("线性代数教材"))
                .andExpect(jsonPath("$.content[0].cover").isNotEmpty());
        // 图片文件确实落在磁盘上
        String file = item.getImages().get(0).getFileName();
        assertThat(java.nio.file.Files.exists(java.nio.file.Path.of(System.getProperty("java.io.tmpdir"),
                "campus-market-test-uploads", file))).isTrue();
        assertThat(admin.getId()).isNotNull();
    }

    @Test
    @DisplayName("发布校验：无图片、非图片内容(伪造 .png)、超过 3 张均被拒绝，且不产生商品记录")
    void publishValidation() {
        User seller = approvedSeller("seller", newAdmin("boss"));
        Category cat = newCategory("杂项");
        var fake = new MockMultipartFile("images", "evil.png", "image/png", "<script>alert(1)</script>".getBytes());

        assertThatThrownBy(() -> itemService.publish(seller.getId(), "t", "d", new BigDecimal("5"), cat.getId(), ItemCondition.GOOD, List.of(), false, false))
                .hasMessageContaining("至少上传 1 张");
        assertThatThrownBy(() -> itemService.publish(seller.getId(), "t", "d", new BigDecimal("5"), cat.getId(), ItemCondition.GOOD, List.of(fake), false, false))
                .hasMessageContaining("仅支持");
        assertThatThrownBy(() -> itemService.publish(seller.getId(), "t", "d", new BigDecimal("5"), cat.getId(), ItemCondition.GOOD,
                List.of(png("1"), png("2"), png("3"), png("4")), false, false))
                .hasMessageContaining("最多上传 3 张");
        assertThat(itemRepo.count()).isZero();
    }

    @Test
    @DisplayName("驳回必须填写理由；驳回后状态为审核驳回，理由被保存，且首页不可见；已处理的商品不能重复审核")
    void rejectNeedsReason() {
        User seller = approvedSeller("seller", newAdmin("boss"));
        Category cat = newCategory("杂项");
        Item it = itemService.publish(seller.getId(), "可疑商品", "d", new BigDecimal("5"), cat.getId(), ItemCondition.GOOD, List.of(png("x")), false, false);

        assertThatThrownBy(() -> itemService.reject(it.getId(), "  "))
                .isInstanceOf(com.campus.market.service.BusinessException.class);
        assertThat(statusOf(it.getId())).isEqualTo(ItemStatus.PENDING);

        itemService.reject(it.getId(), "描述不清");
        Item after = itemRepo.findById(it.getId()).orElseThrow();
        assertThat(after.getStatus()).isEqualTo(ItemStatus.REJECTED);
        assertThat(after.getRejectReason()).isEqualTo("描述不清");
        assertThat(itemService.search(null, null, null, null, null, 0).getContent()).isEmpty();
        assertThatThrownBy(() -> itemService.approve(it.getId())).hasMessageContaining("不在待审核");
    }

    @Test
    @DisplayName("编辑后重新进入待审核并从首页消失；下架后状态为已下架；他人不能编辑/下架")
    void editAndOffShelf() {
        User admin = newAdmin("boss");
        User seller = approvedSeller("seller", admin);
        User other = newUser("other");
        Category cat = newCategory("杂项");
        Item it = onSaleItem(seller, cat, "旧标题", "20");

        assertThatThrownBy(() -> itemService.edit(other.getId(), it.getId(), "x", "y", new BigDecimal("1"), cat.getId(), ItemCondition.GOOD, List.of(), false, false))
                .hasMessageContaining("只能操作自己发布");
        assertThatThrownBy(() -> itemService.offShelf(other.getId(), it.getId())).hasMessageContaining("只能操作自己发布");

        itemService.edit(seller.getId(), it.getId(), "新标题", "新描述", new BigDecimal("22.00"), cat.getId(), ItemCondition.FAIR, List.of(), false, false);
        Item edited = itemRepo.findById(it.getId()).orElseThrow();
        assertThat(edited.getTitle()).isEqualTo("新标题");
        assertThat(edited.getStatus()).isEqualTo(ItemStatus.PENDING);
        assertThat(itemService.search(null, null, null, null, null, 0).getContent()).isEmpty();

        itemService.approve(it.getId());
        itemService.offShelf(seller.getId(), it.getId());
        assertThat(statusOf(it.getId())).isEqualTo(ItemStatus.OFF_SHELF);
        assertThat(itemService.search(null, null, null, null, null, 0).getContent()).isEmpty();
    }

    @Test
    @DisplayName("搜索：分类过滤、关键字(含 % 等特殊字符按字面量处理)、价格区间、排序、分页(每页 8 条)")
    void searchFilterSortPage() {
        User seller = newUser("seller");
        Category book = newCategory("书籍");
        Category digital = newCategory("数码");
        onSaleItem(seller, book, "高等数学", "10");
        onSaleItem(seller, book, "大学物理", "30");
        onSaleItem(seller, digital, "蓝牙耳机", "99");
        onSaleItem(seller, digital, "100%全新键盘", "150");

        assertThat(itemService.search(book.getId(), null, null, null, null, 0).getContent()).hasSize(2);
        assertThat(itemService.search(null, "耳机", null, null, null, 0).getContent()).extracting(Item::getTitle).containsExactly("蓝牙耳机");
        assertThat(itemService.search(null, "%", null, null, null, 0).getContent()).extracting(Item::getTitle).containsExactly("100%全新键盘");
        assertThat(itemService.search(null, null, new BigDecimal("20"), new BigDecimal("100"), null, 0).getContent())
                .extracting(Item::getTitle).containsExactlyInAnyOrder("大学物理", "蓝牙耳机");
        assertThat(itemService.search(null, null, null, null, "price_desc", 0).getContent())
                .extracting(Item::getTitle).containsExactly("100%全新键盘", "蓝牙耳机", "大学物理", "高等数学");

        for (int i = 0; i < 6; i++) {
            onSaleItem(seller, book, "批量商品" + i, "5");
        }
        Page<Item> p0 = itemService.search(null, null, null, null, null, 0);
        Page<Item> p1 = itemService.search(null, null, null, null, null, 1);
        assertThat(p0.getTotalElements()).isEqualTo(10);
        assertThat(p0.getContent()).hasSize(8);
        assertThat(p1.getContent()).hasSize(2);
        assertThat(p0.getTotalPages()).isEqualTo(2);
    }

    @Test
    @DisplayName("分类管理：重名被拒；有商品的分类不能删除；空分类可删除")
    void categoryManagement() {
        User seller = newUser("seller");
        Category used = newCategory("已使用");
        Category empty = newCategory("空分类");
        onSaleItem(seller, used, "商品", "10");

        assertThatThrownBy(() -> categoryService.create("已使用", 9)).hasMessageContaining("已存在");
        assertThatThrownBy(() -> categoryService.delete(used.getId())).hasMessageContaining("仍有商品");
        categoryService.update(empty.getId(), "改名后", 3);
        assertThat(categoryRepo.findById(empty.getId()).orElseThrow().getName()).isEqualTo("改名后");
        categoryService.delete(empty.getId());
        assertThat(categoryRepo.findById(empty.getId())).isEmpty();
    }
}
