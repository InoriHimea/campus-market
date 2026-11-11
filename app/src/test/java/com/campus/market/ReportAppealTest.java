package com.campus.market;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.campus.market.config.AppUserDetails;
import com.campus.market.domain.*;
import com.campus.market.service.ChatService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;

class ReportAppealTest extends AbstractIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired ChatService chat;
    @Autowired com.campus.market.service.ReportService reportService;
    @Autowired com.campus.market.service.CreditService creditService;
    @Autowired com.campus.market.repository.ConversationRepository conversationRepo;
    @Autowired org.springframework.transaction.support.TransactionTemplate tx;
    private static final byte[] PNG = {(byte) 0x89,'P','N','G',13,10,26,10,1,2,3};
    private record Fixture(User admin, User seller, User buyer, User other, Item item) {}
    private Fixture fixture() {
        User a = newAdmin("reportadmin"), s = approvedSeller("reportseller", a), b = newUser("reportbuyer"), o = newUser("reportother");
        return new Fixture(a,s,b,o,onSaleItem(s,newCategory("举报"),"教材","20"));
    }
    private MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder request, User u) { return request.with(user(new AppUserDetails(u))).with(csrf()); }
    private MockMultipartHttpServletRequestBuilder report(String type, Long id, boolean evidence) {
        var request = multipart("/api/reports");
        request.param("targetType",type).param("targetId",id.toString()).param("reason","涉嫌违规请核实");
        if(evidence) request.file(new MockMultipartFile("evidence","private.png","text/html",PNG));
        return request;
    }
    private long submit(User u, String type, Long id, boolean evidence) throws Exception {
        String body = mvc.perform(as(report(type,id,evidence),u)).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return json.readTree(body).path("id").asLong();
    }
    private MockHttpServletRequestBuilder resolve(long id, String action) {
        return post("/api/admin/reports/"+id+"/resolve").contentType(MediaType.APPLICATION_JSON)
                .content("{\"upheld\":true,\"action\":\""+action+"\",\"resolution\":\"查证属实\"}");
    }
    private long appeal(Fixture f, long report) throws Exception {
        String body=mvc.perform(as(post("/api/reports/"+report+"/appeals").contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"请复核处罚事实\"}"),f.seller))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return json.readTree(body).path("id").asLong();
    }
    private MockHttpServletRequestBuilder approve(long id) {
        return post("/api/admin/appeals/"+id+"/resolve").contentType(MediaType.APPLICATION_JSON).content("{\"approved\":true,\"resolution\":\"复核通过\"}");
    }
    private int delta(Long uid) { return jdbc.queryForObject("select coalesce(sum(delta),0) from credit_events where user_id=?",Integer.class,uid); }

    @Test void chatInsertAndReportDecisionDoNotInvertForeignKeyUserLocks() throws Exception {
        Fixture f=fixture();Long conversation=chat.start(f.buyer.getId(),f.item.getId()).id();
        Long message=chat.text(f.seller.getId(),conversation,"原始消息").id();
        long report=submit(f.buyer,"MESSAGE",message,false);
        var conversationHeld=new java.util.concurrent.CountDownLatch(1);
        var usersHeld=new java.util.concurrent.CountDownLatch(1);
        var pool=java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var send=pool.submit(()->tx.execute(status->{
                conversationRepo.lockById(conversation).orElseThrow();conversationHeld.countDown();
                await(usersHeld);return chat.text(f.seller.getId(),conversation,"并发新消息");
            }));
            var decide=pool.submit(()->tx.execute(status->{
                await(conversationHeld);creditService.lockUsers(java.util.List.of(f.buyer.getId(),f.seller.getId()));
                usersHeld.countDown();return reportService.resolve(f.admin.getId(),report,true,"HIDE_MESSAGE","查证属实");
            }));
            assertThat(send.get(10,java.util.concurrent.TimeUnit.SECONDS).content()).isEqualTo("并发新消息");
            assertThat(decide.get(10,java.util.concurrent.TimeUnit.SECONDS).status()).isEqualTo("UPHELD");
            assertThat(chat.page(f.buyer.getId(),conversation,0,50).content()).anyMatch(m->"并发新消息".equals(m.content()));
        } finally { pool.shutdownNow(); }
    }

    private static void await(java.util.concurrent.CountDownLatch latch) {
        try { if(!latch.await(5,java.util.concurrent.TimeUnit.SECONDS))throw new AssertionError("锁顺序测试等待超时"); }
        catch(InterruptedException ex){Thread.currentThread().interrupt();throw new AssertionError(ex);}
    }

    @Test void thirdDistinctReportRaisesPriorityAndEvidenceIsPrivate() throws Exception {
        Fixture f=fixture(); long first=submit(f.buyer,"ITEM",f.item.getId(),true);
        submit(f.other,"ITEM",f.item.getId(),false);
        mvc.perform(as(get("/api/reports/"+first),f.buyer)).andExpect(jsonPath("$.priority").value("NORMAL"));
        submit(newUser("reportthird"),"ITEM",f.item.getId(),false);
        mvc.perform(as(get("/api/reports/"+first),f.buyer)).andExpect(jsonPath("$.priority").value("HIGH"));
        assertThat(jdbc.queryForObject("select count(*) from reports where priority='HIGH'",Long.class)).isEqualTo(3);
        mvc.perform(as(report("ITEM",f.item.getId(),false),f.buyer)).andExpect(status().isConflict());
        mvc.perform(get("/api/reports/"+first+"/evidence")).andExpect(status().isUnauthorized());
        for(User u:new User[]{f.other,f.seller}) {
            mvc.perform(as(get("/api/reports/"+first),u)).andExpect(status().isForbidden());
            mvc.perform(as(get("/api/reports/"+first+"/evidence"),u)).andExpect(status().isForbidden());
        }
        for(User u:new User[]{f.buyer,f.admin}) mvc.perform(as(get("/api/reports/"+first+"/evidence"),u))
                .andExpect(status().isOk()).andExpect(content().bytes(PNG)).andExpect(header().string("Content-Type","image/png"))
                .andExpect(header().string("Cache-Control",org.hamcrest.Matchers.containsString("no-store")));
        mvc.perform(as(get("/api/my/reports"),f.buyer)).andExpect(jsonPath("$[0].id").value(first));
        mvc.perform(as(get("/api/my/penalties"),f.seller)).andExpect(jsonPath("$.length()").value(0));
    }

    @Test void upheldPenaltyEnforcesOnlyOnceAndApprovedAppealRestoresTenCredit() throws Exception {
        Fixture f=fixture(); long first=submit(f.buyer,"USER",f.seller.getId(),true), second=submit(f.other,"USER",f.seller.getId(),false);
        mvc.perform(as(resolve(first,"CREDIT"),f.buyer)).andExpect(status().isForbidden());
        mvc.perform(as(resolve(first,"CREDIT"),f.admin)).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("UPHELD"));
        mvc.perform(as(resolve(first,"CREDIT"),f.admin)).andExpect(status().isConflict());
        mvc.perform(as(resolve(second,"CREDIT"),f.admin)).andExpect(status().isConflict());
        assertThat(delta(f.seller.getId())).isEqualTo(-10);
        mvc.perform(as(get("/api/my/penalties"),f.seller)).andExpect(jsonPath("$[0].id").value(first));
        mvc.perform(as(get("/api/reports/"+first+"/evidence"),f.seller)).andExpect(status().isOk()).andExpect(content().bytes(PNG));
        mvc.perform(as(post("/api/reports/"+first+"/appeals").contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"越权申诉\"}"),f.buyer)).andExpect(status().isForbidden());
        long appeal=appeal(f,first);
        mvc.perform(as(post("/api/reports/"+first+"/appeals").contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"重复申诉\"}"),f.seller)).andExpect(status().isConflict());
        mvc.perform(as(approve(appeal),f.admin)).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("APPROVED"));
        mvc.perform(as(get("/api/reports/"+first),f.seller)).andExpect(jsonPath("$.status").value("REVERSED"));
        mvc.perform(as(approve(appeal),f.admin)).andExpect(status().isConflict());
        assertThat(delta(f.seller.getId())).isZero();
        assertThat(jdbc.queryForObject("select count(*) from credit_events where user_id=? and reason_code='APPEAL_RESTORE' and delta=10",Long.class,f.seller.getId())).isEqualTo(1);
    }

    @Test void offShelfCannotInterfereWithPendingOrPaidLockedTransactions() throws Exception {
        Fixture f=fixture(); long report=submit(f.buyer,"ITEM",f.item.getId(),false);
        TradeOrder order=place(f.buyer.getId(),f.item.getId());
        mvc.perform(as(resolve(report,"OFF_SHELF"),f.admin)).andExpect(status().isConflict());
        orderService.pay(f.buyer.getId(),order.getId());
        mvc.perform(as(resolve(report,"OFF_SHELF"),f.admin)).andExpect(status().isConflict());
        assertThat(statusOf(f.item.getId())).isEqualTo(ItemStatus.LOCKED);
        assertThat(orderRepo.findById(order.getId()).orElseThrow().getStatus()).isEqualTo(OrderStatus.PAID);
        assertThat(delta(f.seller.getId())).isZero();
        mvc.perform(as(get("/api/reports/"+report),f.buyer)).andExpect(jsonPath("$.status").value("PENDING"));
    }

    @Test void offShelfAppealSafelyRestoresUnchangedItem() throws Exception {
        Fixture f=fixture(); long report=submit(f.buyer,"ITEM",f.item.getId(),false);
        mvc.perform(as(resolve(report,"OFF_SHELF"),f.admin)).andExpect(status().isOk());
        assertThat(statusOf(f.item.getId())).isEqualTo(ItemStatus.OFF_SHELF);
        long appeal=appeal(f,report);
        mvc.perform(as(approve(appeal),f.admin)).andExpect(status().isOk());
        assertThat(statusOf(f.item.getId())).isEqualTo(ItemStatus.ON_SALE);
        assertThat(delta(f.seller.getId())).isZero();
    }

    @Test void unsafeRestorationReturns409AndRollsBackAppealAndCredit() throws Exception {
        Fixture f=fixture(); long report=submit(f.buyer,"ITEM",f.item.getId(),false);
        mvc.perform(as(resolve(report,"OFF_SHELF"),f.admin)).andExpect(status().isOk());
        long appeal=appeal(f,report);
        jdbc.update("update items set title='处罚后已编辑' where id=?",f.item.getId());
        mvc.perform(as(approve(appeal),f.admin)).andExpect(status().isConflict());
        assertThat(statusOf(f.item.getId())).isEqualTo(ItemStatus.OFF_SHELF);
        assertThat(delta(f.seller.getId())).isEqualTo(-10);
        mvc.perform(as(get("/api/reports/"+report),f.seller)).andExpect(jsonPath("$.status").value("UPHELD")).andExpect(jsonPath("$.appeal.status").value("PENDING"));
    }

    @Test void onlyMessageRecipientCanReportAndAppealRestoresHiddenMessage() throws Exception {
        Fixture f=fixture(); Long conversation=chat.start(f.buyer.getId(),f.item.getId()).id();
        Long message=chat.text(f.seller.getId(),conversation,"可以在图书馆面交").id();
        mvc.perform(as(report("MESSAGE",message,false),f.other)).andExpect(status().isForbidden());
        mvc.perform(as(report("MESSAGE",message,false),f.seller)).andExpect(status().isForbidden());
        Long pending=chat.text(f.seller.getId(),conversation,"请提供发票").id();
        mvc.perform(as(report("MESSAGE",pending,false),f.buyer)).andExpect(status().isForbidden());
        long report=submit(f.buyer,"MESSAGE",message,false);
        mvc.perform(as(get("/api/reports/"+report),f.other)).andExpect(status().isForbidden());
        long buyerCursor=chat.page(f.buyer.getId(),conversation,0,50).nextSince(),sellerCursor=chat.page(f.seller.getId(),conversation,0,50).nextSince();
        mvc.perform(as(resolve(report,"HIDE_MESSAGE"),f.admin)).andExpect(status().isOk());
        // Both cursors are already past the message: the hide must arrive through updates, not a forward scan.
        assertThat(chat.page(f.buyer.getId(),conversation,buyerCursor,50).content()).isEmpty();
        for(long[] viewer:new long[][]{{f.buyer.getId(),buyerCursor},{f.seller.getId(),sellerCursor}}) {
            assertThat(chat.updates(viewer[0],conversation,viewer[1],java.util.List.of())).anySatisfy(m->{
                assertThat(m.id()).isEqualTo(message);assertThat(m.moderationStatus()).isEqualTo("HIDDEN");
                assertThat(m.content()).isNull();assertThat(m.imageUrl()).isNull();
            });
        }
        assertThat(delta(f.seller.getId())).isEqualTo(-10);
        long appeal=appeal(f,report); mvc.perform(as(approve(appeal),f.admin)).andExpect(status().isOk());
        assertThat(chat.page(f.buyer.getId(),conversation,message,50).content()).anySatisfy(m->{assertThat(m.id()).isGreaterThan(message);assertThat(m.content()).isEqualTo("可以在图书馆面交");});
        assertThat(delta(f.seller.getId())).isZero();
    }
}
