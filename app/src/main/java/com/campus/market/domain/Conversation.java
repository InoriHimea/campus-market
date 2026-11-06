package com.campus.market.domain;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name="conversations")
@org.hibernate.annotations.DynamicUpdate
public class Conversation {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
    @ManyToOne(optional=false) @JoinColumn(name="item_id") private Item item;
    @ManyToOne(optional=false) @JoinColumn(name="buyer_id") private User buyer;
    @ManyToOne(optional=false) @JoinColumn(name="seller_id") private User seller;
    @Column(name="buyer_read_id",nullable=false) private long buyerReadId;
    @Column(name="seller_read_id",nullable=false) private long sellerReadId;
    @Column(name="last_message_at") private LocalDateTime lastMessageAt;
    protected Conversation() {}
    public Conversation(Item item,User buyer) { this.item=item; this.buyer=buyer; this.seller=item.getSeller(); }
    public Long getId(){return id;}
    public Item getItem(){return item;}
    public User getBuyer(){return buyer;}
    public User getSeller(){return seller;}
    public LocalDateTime getLastMessageAt(){return lastMessageAt;}
    public void touch(LocalDateTime at){lastMessageAt=at;}
    public boolean participant(Long uid){return buyer.getId().equals(uid)||seller.getId().equals(uid);}
    public long readId(Long uid){return buyer.getId().equals(uid)?buyerReadId:sellerReadId;}
    public void read(Long uid,long id){if(buyer.getId().equals(uid))buyerReadId=Math.max(buyerReadId,id);else sellerReadId=Math.max(sellerReadId,id);}
    public Long other(Long uid){return buyer.getId().equals(uid)?seller.getId():buyer.getId();}
}
