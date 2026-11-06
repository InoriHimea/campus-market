package com.campus.market.domain;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity @Table(name="appeals")
public class Appeal {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
 @Column(name="report_id",nullable=false,unique=true) private Long reportId;
 @Column(name="user_id",nullable=false) private Long userId;
 @Column(nullable=false,length=2000) private String content;
 @Column(nullable=false,length=10) private String status="PENDING";
 @Column(length=1000) private String resolution;
 @Column(name="created_at",nullable=false) private LocalDateTime createdAt;
 @Column(name="handled_at") private LocalDateTime handledAt;
 protected Appeal(){}
 public Appeal(Long report,Long user,String content,LocalDateTime at){reportId=report;userId=user;this.content=content;createdAt=at;}
 public Long getId(){return id;} public Long getReportId(){return reportId;} public Long getUserId(){return userId;} public String getContent(){return content;} public String getStatus(){return status;} public String getResolution(){return resolution;} public LocalDateTime getCreatedAt(){return createdAt;} public LocalDateTime getHandledAt(){return handledAt;}
 public void resolve(boolean approved,String note,LocalDateTime at){status=approved?"APPROVED":"REJECTED";resolution=note;handledAt=at;}
}
