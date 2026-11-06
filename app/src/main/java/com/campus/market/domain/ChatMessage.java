package com.campus.market.domain;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name="messages")
public class ChatMessage {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
    @ManyToOne(optional=false) @JoinColumn(name="conversation_id") private Conversation conversation;
    @Column(name="sender_id",nullable=false) private Long senderId;
    @Column(nullable=false,length=10) private String kind;
    @Column(length=2000) private String content;
    @Column(name="image_data",columnDefinition="bytea") private byte[] imageData;
    @Column(name="image_type",length=30) private String imageType;
    @Column(name="moderation_status",nullable=false,length=12) private String moderationStatus;
    @Column(name="created_at",nullable=false) private LocalDateTime createdAt;
    protected ChatMessage() {}
    public ChatMessage(Conversation c,Long sender,String kind,String content,byte[] image,String imageType,String status,LocalDateTime at){
        this.conversation=c;this.senderId=sender;this.kind=kind;this.content=content;this.imageData=image;this.imageType=imageType;this.moderationStatus=status;this.createdAt=at;
    }
    public Long getId(){return id;}
    public Conversation getConversation(){return conversation;}
    public Long getSenderId(){return senderId;}
    public String getKind(){return kind;}
    public String getContent(){return content;}
    public byte[] getImageData(){return imageData;}
    public String getImageType(){return imageType;}
    public String getModerationStatus(){return moderationStatus;}
    public LocalDateTime getCreatedAt(){return createdAt;}
    public boolean visible(Long uid){return !"HIDDEN".equals(moderationStatus) && (senderId.equals(uid)||"APPROVED".equals(moderationStatus));}
    public void moderate(boolean approve){moderationStatus=approve?"SUPERSEDED":"REJECTED";}
    public void reportHidden(){moderationStatus="HIDDEN";}
    public ChatMessage approvedCopy(LocalDateTime at){return new ChatMessage(conversation,senderId,kind,content,imageData,imageType,"APPROVED",at);}
}
