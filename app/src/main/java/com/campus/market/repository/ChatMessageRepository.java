package com.campus.market.repository;
import com.campus.market.domain.ChatMessage;
import java.util.List;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
public interface ChatMessageRepository extends JpaRepository<ChatMessage,Long> {
    interface MessageView {
        Long getId(); Long getConversationId(); Long getSenderId(); String getKind(); String getContent();
        String getModerationStatus(); java.time.LocalDateTime getCreatedAt();
    }
    @Query("select m.id as id,m.conversation.id as conversationId,m.senderId as senderId,m.kind as kind,m.content as content,m.moderationStatus as moderationStatus,m.createdAt as createdAt from ChatMessage m where m.conversation.id=:cid and m.id>:since order by m.id asc")
    List<MessageView> scan(@Param("cid") Long conversationId,@Param("since") Long since,Pageable page);
    /** Behind the cursor only report hiding and the viewer's own watched (pending) messages can change. */
    @Query("select m.id as id,m.conversation.id as conversationId,m.senderId as senderId,m.kind as kind,m.content as content,m.moderationStatus as moderationStatus,m.createdAt as createdAt from ChatMessage m where m.conversation.id=:cid and m.id<=:through and (m.moderationStatus='HIDDEN' or (m.senderId=:uid and m.id in :watch)) order by m.id asc")
    List<MessageView> updates(@Param("cid") Long conversationId,@Param("through") Long through,@Param("uid") Long uid,@Param("watch") java.util.Collection<Long> watch);
    @Query("select count(m) from ChatMessage m where m.conversation.id=:cid and m.id>:after and m.senderId<>:uid and m.moderationStatus='APPROVED'")
    long unread(@Param("cid") Long cid,@Param("uid") Long uid,@Param("after") long after);
    @Query("select coalesce(max(m.id),0) from ChatMessage m where m.conversation.id=:cid")
    long lastId(@Param("cid") Long cid);
}
