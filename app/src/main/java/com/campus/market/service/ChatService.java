package com.campus.market.service;

import com.campus.market.domain.*;
import com.campus.market.repository.*;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
@Transactional
public class ChatService {
    private final ConversationRepository conversations;
    private final ChatMessageRepository messages;
    private final ItemRepository items;
    private final UserRepository users;
    private final ModerationService moderation;
    private final TradingEvents events;
    private final Clock clock;
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;
    public ChatService(ConversationRepository conversations,ChatMessageRepository messages,ItemRepository items,UserRepository users,ModerationService moderation,TradingEvents events,Clock clock,org.springframework.jdbc.core.JdbcTemplate jdbc){
        this.conversations=conversations;this.messages=messages;this.items=items;this.users=users;this.moderation=moderation;this.events=events;this.clock=clock;this.jdbc=jdbc;
    }
    public record ConversationDto(Long id,Long itemId,String itemTitle,String itemCover,BigDecimal itemPrice,boolean negotiable,Long buyerId,Long sellerId,String counterpart,long unread,LocalDateTime lastMessageAt){}
    public record MessageDto(Long id,Long conversationId,Long senderId,String kind,String content,String imageUrl,String moderationStatus,LocalDateTime createdAt){}
    public record MessagePage(List<MessageDto> content,long nextSince,boolean hasMore){}
    public record Image(byte[] data,String type){}
    public ConversationDto start(Long uid,Long itemId){return dto(create(itemId,uid),uid);}
    private Conversation create(Long itemId,Long buyerId){
        Item item=items.findById(itemId).orElseThrow(()->new BusinessException("商品不存在"));
        if(item.getSeller().getId().equals(buyerId))throw new BusinessException("不能与自己建立会话");
        users.findById(buyerId).orElseThrow(()->new ForbiddenException("authentication-required","请登录"));
        jdbc.update("insert into conversations(item_id,buyer_id,seller_id) values(?,?,?) on conflict(item_id,buyer_id) do nothing",itemId,buyerId,item.getSeller().getId());
        return conversations.findByItemIdAndBuyerId(itemId,buyerId).orElseThrow();
    }
    public List<ConversationDto> list(Long uid){return conversations.forUser(uid).stream().map(c->dto(c,uid)).toList();}
    public ConversationDto get(Long uid,Long id){return dto(require(uid,id,false),uid);}
    public long unread(Long uid){return conversations.forUser(uid).stream().mapToLong(c->messages.unread(c.getId(),uid,c.readId(uid))).sum();}
    private ConversationDto dto(Conversation c,Long uid){
        Item i=c.getItem();String cover=i.getCoverFile();
        return new ConversationDto(c.getId(),i.getId(),i.getTitle(),cover==null?null:"/uploads/"+cover,i.getPrice(),i.isNegotiable(),c.getBuyer().getId(),c.getSeller().getId(),c.getBuyer().getId().equals(uid)?c.getSeller().getNickname():c.getBuyer().getNickname(),messages.unread(c.getId(),uid,c.readId(uid)),c.getLastMessageAt());
    }
    private Conversation require(Long uid,Long id,boolean lock){
        Conversation c=(lock?conversations.lockById(id):conversations.findById(id)).orElseThrow(()->new ForbiddenException("not-participant","无权访问该会话"));
        if(!c.participant(uid))throw new ForbiddenException("not-participant","无权访问该会话");return c;
    }
    public MessagePage page(Long uid,Long id,long since,int limit){
        require(uid,id,false);
        if(since<0||limit<1||limit>100)throw new BusinessException("消息游标或分页不正确");
        List<ChatMessageRepository.MessageView> scanned=messages.scan(id,since,PageRequest.of(0,limit+1));
        boolean more=scanned.size()>limit;
        List<ChatMessageRepository.MessageView> window=more?scanned.subList(0,limit):scanned;
        long cursor=window.isEmpty()?since:window.get(window.size()-1).getId();
        return new MessagePage(window.stream().filter(m->m.getSenderId().equals(uid)||"APPROVED".equals(m.getModerationStatus())||"HIDDEN".equals(m.getModerationStatus())).map(this::dto).toList(),cursor,more);
    }
    /**
     * Changes behind an already scanned cursor, so polling clients need not rescan history:
     * report-hidden tombstones, plus the caller's own watched messages (pending ones become SUPERSEDED or REJECTED).
     * Approval and appeal restoration append new IDs, which the cursor scan returns.
     */
    public List<MessageDto> updates(Long uid,Long id,long through,List<Long> watch){
        require(uid,id,false);
        List<Long> ids=watch==null?List.of():watch;
        if(through<0||ids.size()>100||ids.stream().anyMatch(Objects::isNull))throw new BusinessException("消息游标或关注列表不正确");
        // An empty IN list is not portable SQL; message IDs start at 1, so 0 matches nothing.
        return messages.updates(id,through,uid,ids.isEmpty()?List.of(0L):ids).stream().map(this::dto).toList();
    }
    public MessageDto text(Long uid,Long id,String text){
        if(text==null||text.isBlank()||text.trim().length()>2000)throw new BusinessException("消息须为 1-2000 个字符");
        Conversation c=require(uid,id,true);
        var review=moderation.checkText(text.trim());
        boolean pending=!review.hits().isEmpty();
        ChatMessage m=save(c,uid,"TEXT",text.trim(),null,null,pending?"PENDING":"APPROVED");
        if(pending)moderation.queueMessage(m,review);
        else events.changed(c.other(uid),"CHAT_MESSAGE","/conversations/"+id);
        return dto(m);
    }
    public MessageDto image(Long uid,Long id,MultipartFile image){
        Conversation c=require(uid,id,true);
        if(image==null||image.isEmpty()||image.getSize()>ImageStorageService.MAX_BYTES)throw new BusinessException("图片不能为空且不能超过 3MB");
        try{
            byte[] bytes=image.getBytes();String ext=ImageStorageService.detectExtension(bytes,Math.min(bytes.length,12));
            if(ext==null)throw new BusinessException("仅支持 JPG / PNG / GIF / WEBP 图片");
            String type="image/"+("jpg".equals(ext)?"jpeg":ext);
            ChatMessage m=save(c,uid,"IMAGE",null,bytes,type,"PENDING");
            moderation.queueMessage(m,null);return dto(m);
        }catch(IOException e){throw new IllegalStateException("图片读取失败",e);}
    }
    private ChatMessage save(Conversation c,Long uid,String kind,String text,byte[] image,String type,String status){
        LocalDateTime at=LocalDateTime.ofInstant(clock.instant(),ZoneId.of("Asia/Shanghai"));
        c.touch(at);
        // IDENTITY allocation occurs only after acquiring c's row lock. The lock is held through commit.
        return messages.saveAndFlush(new ChatMessage(c,uid,kind,text,image,type,status,at));
    }
    public void read(Long uid,Long id,long through){
        Conversation c=require(uid,id,true);
        if(through<0||through>messages.lastId(id))throw new BusinessException("已读游标不正确");
        c.read(uid,through);
    }
    public Image image(Long uid,Long messageId){
        ChatMessage m=messages.findById(messageId).orElseThrow(()->new ForbiddenException("not-participant","无权访问该图片"));
        require(uid,m.getConversation().getId(),false);
        if(!"IMAGE".equals(m.getKind())||!m.visible(uid)||"SUPERSEDED".equals(m.getModerationStatus()))throw new ForbiddenException("not-visible","无权访问该图片");
        return new Image(m.getImageData(),m.getImageType());
    }
    public void system(Long itemId,Long buyerId,String content){
        jdbc.update("insert into conversations(item_id,buyer_id,seller_id) select id,?,seller_id from items where id=? and seller_id<>? on conflict(item_id,buyer_id) do nothing",buyerId,itemId,buyerId);
        Conversation c=conversations.findByItemIdAndBuyerId(itemId,buyerId).orElseThrow();
        c=conversations.lockById(c.getId()).orElseThrow();
        save(c,c.getSeller().getId(),"SYSTEM",content,null,null,"APPROVED");
    }
    private MessageDto dto(ChatMessage m){boolean hidden="HIDDEN".equals(m.getModerationStatus());return new MessageDto(m.getId(),m.getConversation().getId(),m.getSenderId(),m.getKind(),hidden?null:m.getContent(),!hidden&&"IMAGE".equals(m.getKind())?"/api/chat-images/"+m.getId():null,m.getModerationStatus(),m.getCreatedAt());}
    private MessageDto dto(ChatMessageRepository.MessageView m){boolean hidden="HIDDEN".equals(m.getModerationStatus());return new MessageDto(m.getId(),m.getConversationId(),m.getSenderId(),m.getKind(),hidden?null:m.getContent(),!hidden&&"IMAGE".equals(m.getKind())?"/api/chat-images/"+m.getId():null,m.getModerationStatus(),m.getCreatedAt());}
}
