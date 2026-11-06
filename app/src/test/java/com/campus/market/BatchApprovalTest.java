package com.campus.market;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.campus.market.config.AppUserDetails;
import com.campus.market.domain.*;
import com.campus.market.service.AdminOperationService;
import com.campus.market.service.BatchApprovalService;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import java.util.stream.LongStream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class BatchApprovalTest extends AbstractIntegrationTest {
    @Autowired BatchApprovalService batches;
    @Autowired PlatformTransactionManager transactions;
    @Autowired MockMvc mvc;

    private Item pending(User seller, Category category, String title) {
        Item item = new Item();
        item.setSeller(seller);
        item.setCategory(category);
        item.setTitle(title);
        item.setDescription("测试描述");
        item.setPrice(new BigDecimal("10.00"));
        item.setCondition(ItemCondition.GOOD);
        return itemRepo.save(item);
    }

    @Test void mixedBatchCommitsOnlySuccessfulItemsAndReportsMissingItems() throws Exception {
        User admin = newAdmin("root");
        User seller = newUser("seller");
        Category category = newCategory("教材");
        Item first = pending(seller, category, "第一件");
        Item alreadyApproved = onSaleItem(seller, category, "已审核", "10");
        Item last = pending(seller, category, "最后一件");
        jdbc.update("insert into review_queue (target_type,target_id,item_id,title,content,images,risk,hits,status,created_at) "
                        + "values ('ITEM',?,?,?,'描述','[]','MEDIUM','[]','PENDING',current_timestamp)",
                first.getId(), first.getId(), first.getTitle());
        mvc.perform(post("/api/admin/items/batch-approve").with(csrf()).with(user(new AppUserDetails(admin)))
                        .contentType("application/json").content("{\"ids\":[" + first.getId() + ","
                                + alreadyApproved.getId() + ",999999," + last.getId() + "]}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.ok").value(2))
                .andExpect(jsonPath("$.succeeded[0]").value(first.getId()))
                .andExpect(jsonPath("$.succeeded[1]").value(last.getId()))
                .andExpect(jsonPath("$.failed[0].id").value(alreadyApproved.getId()))
                .andExpect(jsonPath("$.failed[1].id").value(999999))
                .andExpect(jsonPath("$.failed[1].reason").value("商品不存在或不可见"));
        assertThat(statusOf(first.getId())).isEqualTo(ItemStatus.ON_SALE);
        assertThat(statusOf(last.getId())).isEqualTo(ItemStatus.ON_SALE);
        assertThat(jdbc.queryForList("select target_id from audit_logs order by id", Long.class))
                .containsExactly(first.getId(), last.getId());
        assertThat(jdbc.queryForObject("select status from review_queue where target_id = ?", String.class, first.getId()))
                .isEqualTo("APPROVED");
    }

    @Test void fiftyItemsWithThreeChangedStatesCommitFortySeven() {
        User admin = newAdmin("root");
        User seller = newUser("seller");
        Category category = newCategory("教材");
        List<Long> ids = new java.util.ArrayList<>();
        for (int i = 0; i < 50; i++) ids.add(pending(seller, category, "商品" + i).getId());
        for (int i = 0; i < 3; i++) itemService.approve(ids.get(i));
        var result = batches.approve(admin.getId(), ids);
        assertThat(result.ok()).isEqualTo(47);
        assertThat(result.failed()).extracting(BatchApprovalService.Failure::id).containsExactlyElementsOf(ids.subList(0, 3));
        assertThat(result.succeeded()).containsExactlyElementsOf(ids.subList(3, 50));
        assertThat(jdbc.queryForObject("select count(*) from audit_logs where action='ITEM_APPROVE'", Integer.class)).isEqualTo(47);
        assertThat(jdbc.queryForObject("select count(*) from items where status='ON_SALE'", Integer.class)).isEqualTo(50);
    }

    @Test void invalidBatchIsRejectedBeforeAnyApproval() throws Exception {
        User admin = newAdmin("root");
        Item item = pending(newUser("seller"), newCategory("教材"), "待审");
        String id = item.getId().toString();
        for (String ids : List.of("null", "[]", "[" + id + ",null]", "[" + id + "," + id + "]",
                LongStream.rangeClosed(1, 51).boxed().toList().toString())) {
            mvc.perform(post("/api/admin/items/batch-approve").with(csrf()).with(user(new AppUserDetails(admin)))
                            .contentType("application/json").content("{\"ids\":" + ids + "}"))
                    .andExpect(status().isBadRequest());
        }
        assertThatThrownBy(() -> batches.approve(admin.getId(), Arrays.asList(item.getId(), null)))
                .isInstanceOf(BatchApprovalService.InvalidBatchException.class);
        assertThat(statusOf(item.getId())).isEqualTo(ItemStatus.PENDING);
        assertThat(jdbc.queryForObject("select count(*) from audit_logs", Integer.class)).isZero();
    }

    @Test void failedAuditRollsBackTheApproval() {
        Item item = pending(newUser("seller"), newCategory("教材"), "待审");
        var result = batches.approve(999999L, List.of(item.getId()));
        assertThat(result.ok()).isZero();
        assertThat(result.failed()).hasSize(1);
        assertThat(statusOf(item.getId())).isEqualTo(ItemStatus.PENDING);
        assertThat(jdbc.queryForObject("select count(*) from audit_logs", Integer.class)).isZero();
    }

    @Test void eachApprovalCommitsIndependentlyOfCallingTransaction() {
        User admin = newAdmin("root");
        Item item = pending(newUser("seller"), newCategory("教材"), "待审");
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            assertThat(batches.approve(admin.getId(), List.of(item.getId())).ok()).isEqualTo(1);
            status.setRollbackOnly();
        });
        assertThat(statusOf(item.getId())).isEqualTo(ItemStatus.ON_SALE);
        assertThat(jdbc.queryForObject("select count(*) from audit_logs", Integer.class)).isEqualTo(1);
    }

    @Test void constraintFailuresAreSafeAndUnexpectedFailuresPropagate() {
        AdminOperationService operations = mock(AdminOperationService.class);
        BatchApprovalService service = new BatchApprovalService(operations, transactions);
        doThrow(new DataIntegrityViolationException("SQL secret constraint details"))
                .when(operations).approveItem(1L, 2L);
        var result = service.approve(1L, List.of(2L, 3L));
        assertThat(result.succeeded()).containsExactly(3L);
        assertThat(result.failed().get(0).reason()).isEqualTo("商品数据冲突，未能审核通过");
        doThrow(new IllegalStateException("unexpected")).when(operations).approveItem(1L, 4L);
        assertThatThrownBy(() -> service.approve(1L, List.of(4L, 5L)))
                .isInstanceOf(IllegalStateException.class).hasMessage("unexpected");
        verify(operations, never()).approveItem(anyLong(), eq(5L));
    }
}
