package com.campus.market.domain;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity @Table(name="reports")
public class Report {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
 @Column(name="target_type",nullable=false,length=10) private String targetType;
 @Column(name="target_id",nullable=false) private Long targetId;
 @Column(name="target_user_id",nullable=false) private Long targetUserId;
 @Column(name="reporter_id",nullable=false) private Long reporterId;
 @Column(nullable=false,length=1000) private String reason;
 @Column(name="evidence_data",columnDefinition="bytea") private byte[] evidenceData;
 @Column(name="evidence_type",length=30) private String evidenceType;
 @Column(nullable=false,length=12) private String status="PENDING";
 @Column(nullable=false,length=6) private String priority="NORMAL";
 @Column(length=1000) private String resolution;
 @Column(nullable=false,length=12) private String action="NONE";
 @Column(name="state_fingerprint",columnDefinition="text") private String stateFingerprint;
 @Column(name="created_at",nullable=false) private LocalDateTime createdAt;
 @Column(name="handled_at") private LocalDateTime handledAt;
 protected Report() {}
 public Report(String type,Long target,Long accused,Long reporter,String reason,byte[] data,String mime,LocalDateTime at){targetType=type;targetId=target;targetUserId=accused;reporterId=reporter;this.reason=reason;evidenceData=data;evidenceType=mime;createdAt=at;}
 public Long getId(){return id;} public String getTargetType(){return targetType;} public Long getTargetId(){return targetId;} public Long getTargetUserId(){return targetUserId;} public Long getReporterId(){return reporterId;} public String getReason(){return reason;} public byte[] getEvidenceData(){return evidenceData;} public String getEvidenceType(){return evidenceType;} public String getStatus(){return status;} public String getPriority(){return priority;} public String getResolution(){return resolution;} public String getAction(){return action;} public String getStateFingerprint(){return stateFingerprint;} public LocalDateTime getCreatedAt(){return createdAt;} public LocalDateTime getHandledAt(){return handledAt;}
 public void prioritize(){priority="HIGH";}
 public void resolve(boolean upheld,String action,String note,String fingerprint,LocalDateTime at){status=upheld?"UPHELD":"DISMISSED";this.action=upheld?action:"NONE";resolution=note;stateFingerprint=fingerprint;handledAt=at;}
 public void reverse(){status="REVERSED";}
}
