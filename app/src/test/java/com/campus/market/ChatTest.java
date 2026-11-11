package com.campus.market;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.campus.market.domain.*;
import com.campus.market.repository.*;
import com.campus.market.service.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;

class ChatTest extends AbstractIntegrationTest {
    @Autowired ChatService chat;
    @Autowired ModerationService moderation;
    @Autowired ReviewQueueRepository reviews;
    @Autowired ChatMessageRepository messages;
    @Autowired MockMvc mvc;
    @Autowired PlatformTransactionManager tx;
    @Autowired com.campus.market.integration.MessagePusher pushes;
    private record Fixture(User admin,User seller,User buyer,User outsider,Long cid){}
    private Fixture fixture(){
        User admin=newAdmin("chatadmin"),seller=approvedSeller("chatseller",admin),buyer=newUser("chatbuyer"),outsider=newUser("chatother");
        Item item=onSaleItem(seller,newCategory("聊天商品"),"教材","30");
        Long cid=chat.start(buyer.getId(),item.getId()).id();
        assertThat(chat.start(buyer.getId(),item.getId()).id()).isEqualTo(cid);
        assertThatThrownBy(()->chat.start(seller.getId(),item.getId())).isInstanceOf(BusinessException.class);
        return new Fixture(admin,seller,buyer,outsider,cid);
    }
    private Long queueFor(Long message){return jdbc.queryForObject("select id from review_queue where target_type='MESSAGE' and target_id=?",Long.class,message);}
    @Test void participantPrivacyModerationAndUnread(){
        Fixture f=fixture();
        assertThatThrownBy(()->chat.get(f.admin.getId(),f.cid)).isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(()->chat.text(f.outsider.getId(),f.cid,"探测")).isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(()->chat.text(f.buyer.getId(),f.cid,"加微信")).isInstanceOf(ContentBlockedException.class);
        assertThat(messages.count()).isZero();
        var pending=chat.text(f.buyer.getId(),f.cid,"请提供发票");
        assertThat(pending.moderationStatus()).isEqualTo("PENDING");
        assertThat(chat.page(f.buyer.getId(),f.cid,0,50).content()).hasSize(1);
        var recipient=chat.page(f.seller.getId(),f.cid,0,50);
        assertThat(recipient.content()).isEmpty();assertThat(recipient.nextSince()).isEqualTo(pending.id());
        assertThat(chat.unread(f.seller.getId())).isZero();assertThat(chat.unread(f.buyer.getId())).isZero();
        chat.read(f.seller.getId(),f.cid,recipient.nextSince());
        moderation.decide(f.admin.getId(),queueFor(pending.id()),true,null);
        var approved=chat.page(f.seller.getId(),f.cid,recipient.nextSince(),50);
        assertThat(approved.content()).singleElement().satisfies(m->{assertThat(m.id()).isGreaterThan(pending.id());assertThat(m.content()).isEqualTo("请提供发票");});
        assertThat(chat.unread(f.seller.getId())).isEqualTo(1);
        chat.read(f.seller.getId(),f.cid,approved.nextSince());assertThat(chat.unread(f.seller.getId())).isZero();
        assertThat(chat.page(f.buyer.getId(),f.cid,0,50).content().get(0).moderationStatus()).isEqualTo("SUPERSEDED");
        assertThatThrownBy(()->moderation.decide(f.admin.getId(),queueFor(pending.id()),true,null)).isInstanceOf(BusinessException.class);
    }
    @Test void privateImageNeverUsesPublicUploadsAndQueueAccessIsExact() throws Exception {
        Fixture f=fixture();byte[] bytes={(byte)0x89,'P','N','G',13,10,26,10,1,2,3};
        var image=chat.image(f.buyer.getId(),f.cid,new MockMultipartFile("image","private.png","text/html",bytes));
        assertThat(chat.image(f.buyer.getId(),image.id()).data()).containsExactly(bytes);
        assertThatThrownBy(()->chat.image(f.seller.getId(),image.id())).isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(()->chat.image(f.outsider.getId(),image.id())).isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(()->chat.image(f.admin.getId(),image.id())).isInstanceOf(ForbiddenException.class);
        Long q=queueFor(image.id());
        mvc.perform(get(image.imageUrl())).andExpect(status().isUnauthorized());
        mvc.perform(get(image.imageUrl()).with(user(new com.campus.market.config.AppUserDetails(f.admin)))).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/moderation/queue/"+q+"/image").with(user(new com.campus.market.config.AppUserDetails(f.admin))))
                .andExpect(status().isOk()).andExpect(content().bytes(bytes)).andExpect(header().string("Content-Type","image/png"))
                .andExpect(header().string("Cache-Control",org.hamcrest.Matchers.containsString("no-store")));
        mvc.perform(get("/api/admin/moderation/queue/"+q+"/image").with(user(new com.campus.market.config.AppUserDetails(f.buyer)))) .andExpect(status().isForbidden());
        moderation.decide(f.admin.getId(),q,true,null);
        var visible=chat.page(f.seller.getId(),f.cid,image.id(),50).content().get(0);
        assertThat(chat.image(f.seller.getId(),visible.id()).data()).containsExactly(bytes);
        assertThatThrownBy(()->chat.image(f.outsider.getId(),visible.id())).isInstanceOf(ForbiddenException.class);
        assertThat(moderation.queuedImage(f.admin.getId(),q).data()).containsExactly(bytes);
        assertThatThrownBy(()->moderation.queuedImage(f.outsider.getId(),q)).isInstanceOf(ForbiddenException.class);
    }
    @Test void pendingRejectedDoesNotLeakAndScannedCursorPagesInvisibleRows(){
        Fixture f=fixture();var a=chat.text(f.buyer.getId(),f.cid,"发票");var b=chat.text(f.buyer.getId(),f.cid,"你好");
        var page=chat.page(f.seller.getId(),f.cid,0,1);
        assertThat(page.content()).isEmpty();assertThat(page.nextSince()).isEqualTo(a.id());assertThat(page.hasMore()).isTrue();
        moderation.decide(f.admin.getId(),queueFor(a.id()),false,"不适合发送");
        var next=chat.page(f.seller.getId(),f.cid,page.nextSince(),1);
        assertThat(next.content()).singleElement().extracting(ChatService.MessageDto::id).isEqualTo(b.id());assertThat(next.hasMore()).isFalse();
    }
    @Test void updatesBehindCursorReturnOnlyOwnWatchedOutcomes(){
        Fixture f=fixture();var pending=chat.text(f.buyer.getId(),f.cid,"请提供发票");chat.text(f.buyer.getId(),f.cid,"你好");
        long through=chat.page(f.buyer.getId(),f.cid,0,50).nextSince();
        // Watching another user's pending ID must not reveal it.
        assertThat(chat.updates(f.seller.getId(),f.cid,through,List.of(pending.id()))).isEmpty();
        assertThatThrownBy(()->chat.updates(f.outsider.getId(),f.cid,through,List.of())).isInstanceOf(ForbiddenException.class);
        assertThat(chat.updates(f.buyer.getId(),f.cid,through,List.of())).isEmpty();
        moderation.decide(f.admin.getId(),queueFor(pending.id()),false,"不适合发送");
        assertThat(chat.updates(f.buyer.getId(),f.cid,through,List.of(pending.id()))).singleElement()
                .satisfies(m->{assertThat(m.id()).isEqualTo(pending.id());assertThat(m.moderationStatus()).isEqualTo("REJECTED");});
        assertThat(chat.updates(f.seller.getId(),f.cid,through,List.of(pending.id()))).isEmpty();
    }
    @Test void rolledBackMessageProducesNeitherNotificationNorPush(){
        Fixture f=fixture();
        int before=pushes.history("user:"+f.seller.getId()).size();
        Long notificationsBefore=jdbc.queryForObject("select count(*) from notifications",Long.class);
        new TransactionTemplate(tx).executeWithoutResult(s->{chat.text(f.buyer.getId(),f.cid,"rollback");s.setRollbackOnly();});
        assertThat(chat.page(f.seller.getId(),f.cid,0,50).content()).isEmpty();
        assertThat(pushes.history("user:"+f.seller.getId())).hasSize(before);
        assertThat(jdbc.queryForObject("select count(*) from notifications",Long.class)).isEqualTo(notificationsBefore);
    }
    @Test void concurrentWritersCannotCommitAnIdBehindAlreadyScannedCursor() throws Exception {
        Fixture f=fixture();ExecutorService pool=Executors.newFixedThreadPool(2);
        CountDownLatch firstInserted=new CountDownLatch(1),allowCommit=new CountDownLatch(1),secondStarted=new CountDownLatch(1);
        try{
            Future<Long> first=pool.submit(()->new TransactionTemplate(tx).execute(s->{
                Long id=chat.text(f.buyer.getId(),f.cid,"first").id();firstInserted.countDown();
                try{if(!allowCommit.await(10,TimeUnit.SECONDS))throw new IllegalStateException("timeout");}catch(InterruptedException e){throw new RuntimeException(e);}return id;
            }));
            assertThat(firstInserted.await(10,TimeUnit.SECONDS)).isTrue();
            Future<Long> second=pool.submit(()->{secondStarted.countDown();return chat.text(f.seller.getId(),f.cid,"second").id();});
            assertThat(secondStarted.await(10,TimeUnit.SECONDS)).isTrue();
            assertThat(chat.page(f.seller.getId(),f.cid,0,50).content()).isEmpty();
            allowCommit.countDown();Long firstId=first.get(10,TimeUnit.SECONDS),secondId=second.get(10,TimeUnit.SECONDS);
            assertThat(secondId).isGreaterThan(firstId);
            var p=chat.page(f.buyer.getId(),f.cid,0,1);assertThat(p.content()).singleElement().extracting(ChatService.MessageDto::id).isEqualTo(firstId);
            assertThat(chat.page(f.buyer.getId(),f.cid,p.nextSince(),1).content()).singleElement().extracting(ChatService.MessageDto::id).isEqualTo(secondId);
        }finally{allowCommit.countDown();pool.shutdownNow();}
    }
}
