package com.campus.market.repository;
import com.campus.market.domain.Conversation;
import jakarta.persistence.LockModeType;
import java.util.*;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
public interface ConversationRepository extends JpaRepository<Conversation,Long> {
    Optional<Conversation> findByItemIdAndBuyerId(Long itemId,Long buyerId);
    @Lock(LockModeType.PESSIMISTIC_WRITE) @Query("select c from Conversation c where c.id=:id")
    Optional<Conversation> lockById(@Param("id") Long id);
    @Query("select c from Conversation c where c.buyer.id=:uid or c.seller.id=:uid order by c.lastMessageAt desc nulls last,c.id desc")
    List<Conversation> forUser(@Param("uid") Long uid);
}
