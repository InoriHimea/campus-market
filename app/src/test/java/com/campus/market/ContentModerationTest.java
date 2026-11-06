package com.campus.market;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.campus.market.config.AppUserDetails;
import com.campus.market.domain.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** Exercises persisted moderation policy and real publication/visibility transitions through HTTP. */
class ContentModerationTest extends AbstractIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    User admin;
    User seller;
    User buyer;
    Category category;

    @BeforeEach void prepare() {
        admin = newAdmin("moderator");
        seller = approvedSeller("seller", admin);
        buyer = newUser("buyer");
        category = newCategory("教材");
    }

    private MockMultipartFile png() {
        return new MockMultipartFile("images", "book.png", "image/png",
                new byte[]{(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, 0});
    }

    private JsonNode json(ResultActions result) throws Exception {
        return mapper.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private JsonNode addWord(String word, String strategy) throws Exception {
        return json(mvc.perform(post("/api/admin/moderation/words").with(csrf())
                        .with(user(new AppUserDetails(admin))).contentType("application/json")
                        .content(mapper.writeValueAsString(java.util.Map.of("word", word, "strategy", strategy, "enabled", true))))
                .andExpect(status().isCreated()));
    }

    private void updateWord(long id, String word, String strategy, boolean enabled) throws Exception {
        mvc.perform(put("/api/admin/moderation/words/{id}", id).with(csrf())
                        .with(user(new AppUserDetails(admin))).contentType("application/json")
                        .content(mapper.writeValueAsString(java.util.Map.of("word", word, "strategy", strategy, "enabled", enabled))))
                .andExpect(status().is2xxSuccessful());
    }

    private ResultActions publish(String title, boolean draft) throws Exception {
        return mvc.perform(multipart("/api/items").file(png()).with(csrf())
                .with(user(new AppUserDetails(seller))).param("title", title).param("description", "完整描述")
                .param("price", "10").param("categoryId", category.getId().toString())
                .param("condition", "GOOD").param("draft", Boolean.toString(draft)));
    }

    private ResultActions comment(Item item, User author, String text) throws Exception {
        return mvc.perform(post("/api/items/{id}/comments", item.getId()).with(csrf())
                .with(user(new AppUserDetails(author))).contentType("application/json")
                .content(mapper.writeValueAsString(java.util.Map.of("content", text))));
    }

    private ResultActions reply(long commentId, String text) throws Exception {
        return mvc.perform(post("/api/comments/{id}/reply", commentId).with(csrf())
                .with(user(new AppUserDetails(seller))).contentType("application/json")
                .content(mapper.writeValueAsString(java.util.Map.of("content", text))));
    }

    private JsonNode queue(String status) throws Exception {
        return json(mvc.perform(get("/api/admin/moderation/queue").param("status", status).param("page", "0")
                .with(user(new AppUserDetails(admin)))).andExpect(status().isOk()));
    }

    private JsonNode pending(String targetType, long targetId) throws Exception {
        for (JsonNode entry : queue("PENDING").path("content")) {
            if (entry.path("targetType").asText().equals(targetType) && entry.path("targetId").asLong() == targetId) return entry;
        }
        throw new AssertionError("No pending " + targetType + " review for " + targetId);
    }

    private ResultActions decide(long id, String decision, String reason) throws Exception {
        return mvc.perform(post("/api/admin/moderation/queue/{id}/{decision}", id, decision).with(csrf())
                .with(user(new AppUserDetails(admin))).contentType("application/json")
                .content(mapper.writeValueAsString(java.util.Map.of("reason", reason))));
    }

    @Test void wordsCrudIsAdminOnlyAndChangesLivePolicy() throws Exception {
        mvc.perform(get("/api/admin/moderation/words").with(user(new AppUserDetails(buyer))))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/moderation/queue").with(user(new AppUserDetails(buyer))))
                .andExpect(status().isForbidden());
        JsonNode word = addWord("测试专用禁词", "BLOCK");
        long id = word.path("id").asLong();
        assertThat(id).isPositive();
        assertThat(jdbc.queryForObject("select strategy from sensitive_words where id=?", String.class, id)).isEqualTo("BLOCK");
        JsonNode words = json(mvc.perform(get("/api/admin/moderation/words").with(user(new AppUserDetails(admin))))
                .andExpect(status().isOk()));
        assertThat(words.toString()).contains("测试专用禁词", "BLOCK");
        publish("测试专用禁词", false).andExpect(status().isBadRequest());
        updateWord(id, "测试专用禁词", "REVIEW", true);
        long itemId = json(publish("测试专用禁词", false).andExpect(status().isCreated())).path("id").asLong();
        assertThat(pending("ITEM", itemId).path("hits").toString()).contains("测试专用禁词");
        updateWord(id, "测试专用禁词", "BLOCK", false);
        Item publicItem = onSaleItem(seller, category, "公开教材", "10");
        comment(publicItem, buyer, "测试专用禁词").andExpect(status().isCreated())
                .andExpect(jsonPath("$.moderationStatus").value("APPROVED"));
        mvc.perform(delete("/api/admin/moderation/words/{id}", id).with(csrf()).with(user(new AppUserDetails(admin))))
                .andExpect(status().is2xxSuccessful());
        assertThat(jdbc.queryForObject("select count(*) from sensitive_words where id=?", Integer.class, id)).isZero();
    }

    @Test void blockedPublicationCommentAndReplyReturnEvidenceWithoutSavingRejectedText() throws Exception {
        addWord("测试拦截词", "BLOCK");
        publish("含测试拦截词的标题", false).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.hits[0].rule").value("测试拦截词"))
                .andExpect(jsonPath("$.hits[0].excerpt").isNotEmpty())
                .andExpect(jsonPath("$.hits[0].risk").value("HIGH"));
        assertThat(itemRepo.count()).isZero();
        assertThat(jdbc.queryForObject("select count(*) from review_queue", Integer.class)).isZero();
        Item item = onSaleItem(seller, category, "公开教材", "10");
        comment(item, buyer, "测试拦截词").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.hits[0].rule").value("测试拦截词"));
        assertThat(jdbc.queryForObject("select count(*) from comments", Integer.class)).isZero();
        long commentId = json(comment(item, buyer, "可以验货吗").andExpect(status().isCreated())).path("id").asLong();
        reply(commentId, "测试拦截词").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.hits[0].rule").value("测试拦截词"));
        assertThat(jdbc.queryForObject("select reply from comments where id=?", String.class, commentId)).isNull();
        assertThat(jdbc.queryForObject("select count(*) from review_queue", Integer.class)).isZero();
        reply(commentId, "正常回复").andExpect(status().is2xxSuccessful());
        assertThat(jdbc.queryForObject("select reply from comments where id=?", String.class, commentId)).isEqualTo("正常回复");
        mvc.perform(multipart("/api/items/{id}", item.getId())
                        .with(request -> { request.setMethod("PUT"); return request; }).with(csrf())
                        .with(user(new AppUserDetails(seller))).param("title", "测试拦截词")
                        .param("description", "试图覆盖原商品").param("price", "9")
                        .param("categoryId", category.getId().toString()).param("condition", "GOOD"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.hits[0].rule").value("测试拦截词"));
        assertThat(itemRepo.findById(item.getId()).orElseThrow().getTitle()).isEqualTo("公开教材");
        assertThat(statusOf(item.getId())).isEqualTo(ItemStatus.ON_SALE);
    }

    @Test void draftsDoNotQueueButPublicationUsesLatestDatabaseRules() throws Exception {
        long id = json(publish("规则生效前草稿", true).andExpect(status().isCreated())).path("id").asLong();
        assertThat(queue("PENDING").path("total").asLong()).isZero();
        long wordId = addWord("规则生效前", "BLOCK").path("id").asLong();
        publish("规则生效前禁止草稿", true).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.hits[0].rule").value("规则生效前"));
        assertThat(itemRepo.count()).isEqualTo(1);
        mvc.perform(post("/api/items/{id}/publish", id).with(csrf()).with(user(new AppUserDetails(seller))))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.hits[0].rule").value("规则生效前"));
        assertThat(statusOf(id)).isEqualTo(ItemStatus.DRAFT);
        assertThat(queue("PENDING").path("total").asLong()).isZero();
        updateWord(wordId, "规则生效前", "REVIEW", true);
        mvc.perform(post("/api/items/{id}/publish", id).with(csrf()).with(user(new AppUserDetails(seller))))
                .andExpect(status().isOk());
        assertThat(pending("ITEM", id).path("hits").toString()).contains("规则生效前");
    }

    @Test void itemQueueContainsActualSnapshotAndApprovalPublishesTheRealItem() throws Exception {
        addWord("人工复核", "REVIEW");
        long id = json(publish("人工复核教材", false).andExpect(status().isCreated())).path("id").asLong();
        JsonNode entry = pending("ITEM", id);
        assertThat(entry.path("itemId").asLong()).isEqualTo(id);
        assertThat(entry.path("title").asText()).isEqualTo("人工复核教材");
        assertThat(entry.path("content").asText()).isEqualTo("完整描述");
        assertThat(entry.path("images").size()).isEqualTo(1);
        assertThat(entry.path("images").get(0).asText()).isEqualTo(
                jdbc.queryForObject("select file_name from item_images where item_id=?", String.class, id));
        assertThat(entry.path("hits").toString()).contains("人工复核");
        assertThat(entry.path("risk").asText()).isEqualTo("UNKNOWN");
        assertThat(entry.path("hits").toString()).contains("IMAGE_MANUAL_REVIEW", "UNKNOWN", "MEDIUM");
        assertThat(entry.path("createdAt").asText()).isNotBlank();
        assertThat(statusOf(id)).isEqualTo(ItemStatus.PENDING);
        mvc.perform(get("/api/items/{id}", id)).andExpect(status().isNotFound());
        decide(entry.path("id").asLong(), "approve", "").andExpect(status().is2xxSuccessful());
        assertThat(statusOf(id)).isEqualTo(ItemStatus.ON_SALE);
        assertThat(itemRepo.findById(id).orElseThrow().getExpireAt()).isNotNull();
        mvc.perform(get("/api/items/{id}", id)).andExpect(status().isOk());
        assertThat(queue("APPROVED").path("content").toString()).contains("人工复核教材", "reviewedAt");
        decide(entry.path("id").asLong(), "reject", "过期操作").andExpect(status().isConflict());
        assertThat(statusOf(id)).isEqualTo(ItemStatus.ON_SALE);
    }

    @Test void pendingCommentAndReplyStayPrivateUntilTheirOwnApproval() throws Exception {
        addWord("人工复核", "REVIEW");
        Item item = onSaleItem(seller, category, "公开教材", "10");
        long commentId = json(comment(item, buyer, "人工复核留言").andExpect(status().isCreated())
                .andExpect(jsonPath("$.moderationStatus").value("PENDING"))).path("id").asLong();
        mvc.perform(get("/api/items/{id}/comments", item.getId())).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/api/items/{id}/comments", item.getId()).with(user(new AppUserDetails(buyer))))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].moderationStatus").value("PENDING"));
        JsonNode entry = pending("COMMENT", commentId);
        assertThat(entry.path("itemId").asLong()).isEqualTo(item.getId());
        assertThat(entry.path("content").asText()).isEqualTo("人工复核留言");
        decide(entry.path("id").asLong(), "approve", "").andExpect(status().is2xxSuccessful());
        mvc.perform(get("/api/items/{id}/comments", item.getId())).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].content").value("人工复核留言"))
                .andExpect(jsonPath("$[0].moderationStatus").value("APPROVED"));
        reply(commentId, "人工复核回复").andExpect(status().is2xxSuccessful());
        mvc.perform(get("/api/items/{id}/comments", item.getId())).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].reply").isEmpty());
        mvc.perform(get("/api/items/{id}/comments", item.getId()).with(user(new AppUserDetails(seller))))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].reply").value("人工复核回复"))
                .andExpect(jsonPath("$[0].replyModerationStatus").value("PENDING"));
        entry = pending("REPLY", commentId);
        assertThat(entry.path("content").asText()).isEqualTo("人工复核回复");
        decide(entry.path("id").asLong(), "approve", "").andExpect(status().is2xxSuccessful());
        mvc.perform(get("/api/items/{id}/comments", item.getId())).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].reply").value("人工复核回复"))
                .andExpect(jsonPath("$[0].replyModerationStatus").value("APPROVED"));
    }

    @Test void rejectedItemCommentAndReplyRemainHiddenAndRetainReviewReason() throws Exception {
        addWord("人工复核", "REVIEW");
        long id = json(publish("人工复核商品", false).andExpect(status().isCreated())).path("id").asLong();
        JsonNode entry = pending("ITEM", id);
        decide(entry.path("id").asLong(), "reject", "").andExpect(status().isBadRequest());
        decide(entry.path("id").asLong(), "reject", "资料不符").andExpect(status().is2xxSuccessful());
        assertThat(statusOf(id)).isNotEqualTo(ItemStatus.ON_SALE);
        mvc.perform(get("/api/items/{id}", id)).andExpect(status().isNotFound());
        Item item = onSaleItem(seller, category, "公开教材", "10");
        long rejectedId = json(comment(item, buyer, "人工复核留言").andExpect(status().isCreated())).path("id").asLong();
        decide(pending("COMMENT", rejectedId).path("id").asLong(), "reject", "留言不符")
                .andExpect(status().is2xxSuccessful());
        mvc.perform(get("/api/items/{id}/comments", item.getId())).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
        long approvedId = json(comment(item, buyer, "正常问题").andExpect(status().isCreated())).path("id").asLong();
        reply(approvedId, "人工复核回复").andExpect(status().is2xxSuccessful());
        decide(pending("REPLY", approvedId).path("id").asLong(), "reject", "回复不符")
                .andExpect(status().is2xxSuccessful());
        mvc.perform(get("/api/items/{id}/comments", item.getId())).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].reply").isEmpty());
        JsonNode rejected = queue("REJECTED");
        assertThat(rejected.path("total").asInt()).isEqualTo(3);
        assertThat(rejected.path("content").toString()).contains("资料不符", "留言不符", "回复不符");
    }

    @Test void editingAndDeletingSeededRulesChangesLiveMatching() throws Exception {
        Item item = onSaleItem(seller, category, "公开教材", "10");
        long seededId = jdbc.queryForObject("select id from sensitive_words where word='代考'", Long.class);
        comment(item, buyer, "代考").andExpect(status().isBadRequest());
        updateWord(seededId, "代考", "REVIEW", true);
        long commentId = json(comment(item, buyer, "代考").andExpect(status().isCreated())).path("id").asLong();
        assertThat(pending("COMMENT", commentId).path("risk").asText()).isEqualTo("MEDIUM");
        mvc.perform(delete("/api/admin/moderation/words/{id}", seededId).with(csrf())
                        .with(user(new AppUserDetails(admin)))).andExpect(status().is2xxSuccessful());
        comment(item, buyer, "代考").andExpect(status().isCreated())
                .andExpect(jsonPath("$.moderationStatus").value("APPROVED"));
    }

    @Test void concurrentReviewDecisionsCommitExactlyOneOutcomeAndOneAudit() throws Exception {
        long itemId = json(publish("待审核教材", false).andExpect(status().isCreated())).path("id").asLong();
        long reviewId = pending("ITEM", itemId).path("id").asLong();
        int auditBefore = jdbc.queryForObject("select count(*) from audit_logs", Integer.class);
        var executor = java.util.concurrent.Executors.newFixedThreadPool(2);
        var start = new java.util.concurrent.CountDownLatch(1);
        try {
            var approve = executor.submit(() -> {
                start.await();
                return decide(reviewId, "approve", "").andReturn().getResponse().getStatus();
            });
            var reject = executor.submit(() -> {
                start.await();
                return decide(reviewId, "reject", "资料不符").andReturn().getResponse().getStatus();
            });
            start.countDown();
            var statuses = List.of(approve.get(20, java.util.concurrent.TimeUnit.SECONDS),
                    reject.get(20, java.util.concurrent.TimeUnit.SECONDS));
            assertThat(statuses).contains(409);
            assertThat(statuses.stream().filter(s -> s >= 200 && s < 300).count()).isEqualTo(1);
            assertThat(jdbc.queryForObject("select count(*) from audit_logs", Integer.class)).isEqualTo(auditBefore + 1);
            String outcome = jdbc.queryForObject("select status from review_queue where id=?", String.class, reviewId);
            assertThat(outcome).isIn("APPROVED", "REJECTED");
            assertThat(statusOf(itemId) == ItemStatus.ON_SALE).isEqualTo(outcome.equals("APPROVED"));
        } finally {
            executor.shutdownNow();
        }
    }

    @Test void originalAdminItemDecisionsResolveModerationQueueAndPreventDuplicateDecisions() throws Exception {
        long approvedId = json(publish("待通过教材", false).andExpect(status().isCreated())).path("id").asLong();
        long approvedReview = pending("ITEM", approvedId).path("id").asLong();
        mvc.perform(post("/api/admin/items/{id}/approve", approvedId).with(csrf())
                        .with(user(new AppUserDetails(admin)))).andExpect(status().isOk());
        assertThat(statusOf(approvedId)).isEqualTo(ItemStatus.ON_SALE);
        assertThat(jdbc.queryForObject("select status from review_queue where id=?", String.class, approvedReview))
                .isEqualTo("APPROVED");
        decide(approvedReview, "reject", "重复决定").andExpect(status().isConflict());
        long rejectedId = json(publish("待驳回教材", false).andExpect(status().isCreated())).path("id").asLong();
        long rejectedReview = pending("ITEM", rejectedId).path("id").asLong();
        mvc.perform(post("/api/admin/items/{id}/reject", rejectedId).with(csrf())
                        .with(user(new AppUserDetails(admin))).contentType("application/json")
                        .content("{\"reason\":\"资料不完整\"}")).andExpect(status().isOk());
        assertThat(statusOf(rejectedId)).isEqualTo(ItemStatus.REJECTED);
        assertThat(jdbc.queryForObject("select status from review_queue where id=?", String.class, rejectedReview))
                .isEqualTo("REJECTED");
        assertThat(jdbc.queryForObject("select reason from review_queue where id=?", String.class, rejectedReview))
                .isEqualTo("资料不完整");
        assertThat(queue("PENDING").path("total").asInt()).isZero();
        decide(rejectedReview, "approve", "").andExpect(status().isConflict());
        assertThat(statusOf(rejectedId)).isEqualTo(ItemStatus.REJECTED);
    }

    @Test void editingPendingItemSupersedesOldReviewAndCannotApproveStaleSnapshot() throws Exception {
        addWord("人工复核", "REVIEW");
        long id = json(publish("人工复核旧标题", false).andExpect(status().isCreated())).path("id").asLong();
        long oldReview = pending("ITEM", id).path("id").asLong();
        itemService.edit(seller.getId(), id, "人工复核新标题", "新描述", BigDecimal.TEN, category.getId(),
                ItemCondition.GOOD, List.of(), false, false);
        JsonNode current = pending("ITEM", id);
        assertThat(current.path("id").asLong()).isNotEqualTo(oldReview);
        assertThat(current.path("title").asText()).isEqualTo("人工复核新标题");
        assertThat(queue("PENDING").path("total").asInt()).isEqualTo(1);
        assertThat(queue("SUPERSEDED").path("content").toString()).contains("人工复核旧标题");
        int auditBefore = jdbc.queryForObject("select count(*) from audit_logs", Integer.class);
        decide(oldReview, "approve", "").andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("select count(*) from audit_logs", Integer.class)).isEqualTo(auditBefore);
        assertThat(statusOf(id)).isEqualTo(ItemStatus.PENDING);
        decide(current.path("id").asLong(), "approve", "").andExpect(status().is2xxSuccessful());
        assertThat(itemRepo.findById(id).orElseThrow().getTitle()).isEqualTo("人工复核新标题");
        assertThat(statusOf(id)).isEqualTo(ItemStatus.ON_SALE);
    }
}
