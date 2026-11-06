package com.campus.market.service;

import com.campus.market.domain.*;
import com.campus.market.repository.*;
import jakarta.persistence.EntityManager;
import java.io.IOException;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.data.domain.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

/** Trust decisions lock accused user -> item/conversation -> report -> appeal. */
@Service @Transactional
public class ReportService {
 private final ReportRepository reports; private final AppealRepository appeals; private final UserRepository users;
 private final ItemRepository items; private final ChatMessageRepository messages; private final ConversationRepository conversations;
 private final AuditLogRepository audits; private final CreditService credit; private final TradingEvents events;
 private final EntityManager em; private final JdbcTemplate jdbc; private final Clock clock;
 private final AdminPermissionService permissions;
 public ReportService(ReportRepository reports,AppealRepository appeals,UserRepository users,ItemRepository items,ChatMessageRepository messages,ConversationRepository conversations,AuditLogRepository audits,CreditService credit,TradingEvents events,EntityManager em,JdbcTemplate jdbc,Clock clock,AdminPermissionService permissions){this.reports=reports;this.appeals=appeals;this.users=users;this.items=items;this.messages=messages;this.conversations=conversations;this.audits=audits;this.credit=credit;this.events=events;this.em=em;this.jdbc=jdbc;this.clock=clock;this.permissions=permissions;}
 public record AppealDto(Long id,Long reportId,Long userId,String content,String status,String resolution,LocalDateTime createdAt,LocalDateTime handledAt){}
 public record ReportDto(Long id,String targetType,Long targetId,Long targetUserId,Long reporterId,String reporterNickname,String reason,String status,String priority,String resolution,String action,String evidenceUrl,LocalDateTime createdAt,LocalDateTime handledAt,AppealDto appeal,String targetContent){}
 public ReportDto submit(Long uid,String type,Long target,String reason,MultipartFile evidence){
  requireUser(uid); reason=text(reason,1000,"举报理由");
  if(type==null||!Set.of("ITEM","USER","MESSAGE").contains(type)||target==null)throw new BusinessException("举报对象不正确");
  Long accused=accused(type,target,uid); if(uid.equals(accused))throw new BusinessException("不能举报自己");
  credit.lockUsers(List.of(uid,accused));
  if(requireUser(accused).getRole()!=Role.USER)throw new BusinessException("不能举报管理员");
  lockTarget(type,target); accused(type,target,uid);
  if(reports.existsByReporterIdAndTargetTypeAndTargetId(uid,type,target))throw new BusinessException("你已举报过该对象");
  byte[] data=null;String mime=null;
  if(evidence!=null&&!evidence.isEmpty()){
   if(evidence.getSize()>ImageStorageService.MAX_BYTES)throw new BusinessException("证据图片不能超过 3MiB");
   try{data=evidence.getBytes();String ext=ImageStorageService.detectExtension(data,Math.min(data.length,12));if(ext==null)throw new BusinessException("证据仅支持 JPG / PNG / GIF / WEBP 图片");mime="image/"+("jpg".equals(ext)?"jpeg":ext);}catch(IOException ex){throw new IllegalStateException("证据读取失败",ex);}
  }
  Report report=reports.saveAndFlush(new Report(type,target,accused,uid,reason,data,mime,now()));
  List<Report> same=reports.findByTargetTypeAndTargetId(type,target);if(same.size()>=3)same.forEach(Report::prioritize);
  return dto(report);
 }
 private Long accused(String type,Long target,Long viewer){
  if("USER".equals(type)){User u=requireUser(target);if(u.getRole()!=Role.USER)throw new BusinessException("不能举报管理员");return target;}
  if("ITEM".equals(type)){Item i=items.findById(target).orElseThrow(()->new BusinessException("商品不存在"));
   boolean transaction=Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from orders where item_id=? and (buyer_id=? or seller_id=?))",Boolean.class,target,viewer,viewer));
   if(!ItemService.isPublic(i.getStatus())&&!transaction)throw new ForbiddenException("not-visible","无权举报该商品");return i.getSeller().getId();}
  ChatMessage m=messages.findById(target).orElseThrow(()->new BusinessException("消息不存在"));
  if(!m.getConversation().participant(viewer)||m.getSenderId().equals(viewer)||!"APPROVED".equals(m.getModerationStatus())||"SYSTEM".equals(m.getKind()))throw new ForbiddenException("not-reportable","只能举报自己会话中对方已通过审核的消息");
  return m.getSenderId();
 }
 public List<ReportDto> mine(Long uid){requireUser(uid);return reports.findByReporterIdOrderByCreatedAtDesc(uid).stream().map(this::dto).toList();}
 public List<ReportDto> penalties(Long uid){requireUser(uid);return reports.findByTargetUserIdAndStatusInOrderByCreatedAtDesc(uid,List.of("UPHELD","REVERSED")).stream().map(this::dto).toList();}
 public ReportDto detail(Long uid,Long id){Report r=reports.findById(id).orElseThrow(()->new BusinessException("举报不存在"));authorize(uid,r);return dto(r);}
 public ChatService.Image evidence(Long uid,Long id){Report r=reports.findById(id).orElseThrow(()->new BusinessException("举报不存在"));authorize(uid,r);if(r.getEvidenceData()==null)throw new BusinessException("无证据附件");return new ChatService.Image(r.getEvidenceData(),r.getEvidenceType());}
 private void authorize(Long uid,Report r){requireUser(uid);if(r.getReporterId().equals(uid)||(r.getTargetUserId().equals(uid)&&Set.of("UPHELD","REVERSED").contains(r.getStatus()))||permissions.has(uid,AdminPermission.SUPPORT))return;throw new ForbiddenException("ADMIN_PERMISSION_DENIED","无权访问举报材料");}
 public Page<ReportDto> page(Long admin,int page,String status){admin(admin);if(!Set.of("PENDING","DISMISSED","UPHELD","REVERSED").contains(status))throw new BusinessException("举报状态不正确");return reports.queue(status,PageRequest.of(Math.max(0,page),10)).map(this::dto);}
 public ReportDto resolve(Long operator,Long id,boolean upheld,String action,String resolution){
  admin(operator);resolution=text(resolution,1000,"处理说明");if(action==null||!Set.of("NONE","CREDIT","OFF_SHELF","HIDE_MESSAGE").contains(action))throw new BusinessException("处罚方式不正确");
  Report r=lockReport(id);if(!"PENDING".equals(r.getStatus()))throw new BusinessException("举报已处理");String fingerprint=null;
  if(upheld){
   if(reports.existsByTargetTypeAndTargetIdAndStatus(r.getTargetType(),r.getTargetId(),"UPHELD"))throw new BusinessException("该对象已有生效处罚，请将重复举报驳回");
   if("OFF_SHELF".equals(action)){
    if(!"ITEM".equals(r.getTargetType()))throw new BusinessException("只能下架商品");Item i=items.findById(r.getTargetId()).orElseThrow();em.refresh(i);
    if(i.getStatus()!=ItemStatus.ON_SALE)throw new BusinessException("仅可下架当前在售商品，不能干预已付款或锁定交易");
    i.setStatus(ItemStatus.OFF_SHELF);i.setOffShelfReason("REPORT");i.setUpdatedAt(now());em.flush();fingerprint=itemFingerprint(i);
   }else if("HIDE_MESSAGE".equals(action)){
    if(!"MESSAGE".equals(r.getTargetType()))throw new BusinessException("只能隐藏消息");ChatMessage m=messages.findById(r.getTargetId()).orElseThrow();em.refresh(m);
    if(!"APPROVED".equals(m.getModerationStatus()))throw new BusinessException("消息已不可见");m.reportHidden();fingerprint="HIDDEN:"+m.getId();notifyChat(m);
   }
   credit.append(r.getTargetUserId(),-10,"REPORT_VIOLATION",r.getId());
  }
  r.resolve(upheld,action,resolution,fingerprint,now());audit(operator,"REPORT_RESOLVE","REPORT",id,resolution);notifyParties(r);return dto(r);
 }
 public AppealDto appeal(Long uid,Long reportId,String content){
  content=text(content,2000,"申诉内容");Report snapshot=reports.findById(reportId).orElseThrow(()->new BusinessException("举报不存在"));
  if(!snapshot.getTargetUserId().equals(uid))throw new ForbiddenException("not-accused","仅被处罚人可以申诉");
  Report r=lockReport(reportId);if(!"UPHELD".equals(r.getStatus())||appeals.findByReportId(reportId).isPresent())throw new BusinessException("仅生效处罚可申诉一次");
  return appealDto(appeals.saveAndFlush(new Appeal(reportId,uid,content,now())));
 }
 public Page<AppealDto> appeals(Long operator,int page,String status){admin(operator);if(!Set.of("PENDING","APPROVED","REJECTED").contains(status))throw new BusinessException("申诉状态不正确");return appeals.findByStatusOrderByCreatedAtAscIdAsc(status,PageRequest.of(Math.max(0,page),10)).map(this::appealDto);}
 public AppealDto resolveAppeal(Long operator,Long id,boolean approved,String resolution){
  admin(operator);resolution=text(resolution,1000,"申诉处理说明");Appeal snapshot=appeals.findById(id).orElseThrow(()->new BusinessException("申诉不存在"));
  Report r=lockReport(snapshot.getReportId());Appeal a=appeals.lockById(id).orElseThrow();em.refresh(a);
  if(!"PENDING".equals(a.getStatus())||!"UPHELD".equals(r.getStatus()))throw new BusinessException("申诉或处罚已处理");
  if(approved){
   if("OFF_SHELF".equals(r.getAction())){
    Item i=items.findById(r.getTargetId()).orElseThrow();em.refresh(i);User seller=users.findById(r.getTargetUserId()).orElseThrow();
    if(!Objects.equals(r.getStateFingerprint(),itemFingerprint(i))||i.getStatus()!=ItemStatus.OFF_SHELF||!"REPORT".equals(i.getOffShelfReason())||!seller.isEnabled()||seller.getSellerStatus()!=SellerStatus.APPROVED||seller.getCampusVerifiedAt()==null||i.getExpireAt()==null||!i.getExpireAt().isAfter(now()))throw new BusinessException("商品已改变、到期或卖家权限受限，不能安全恢复；本次申诉未生效");
    i.setStatus(ItemStatus.ON_SALE);i.setOffShelfReason(null);i.setUpdatedAt(now());
   }else if("HIDE_MESSAGE".equals(r.getAction())){
    ChatMessage m=messages.findById(r.getTargetId()).orElseThrow();em.refresh(m);
    if(!"HIDDEN".equals(m.getModerationStatus())||!Objects.equals(r.getStateFingerprint(),"HIDDEN:"+m.getId()))throw new BusinessException("消息状态已变化，不能安全恢复");
    messages.saveAndFlush(m.approvedCopy(now()));m.getConversation().touch(now());notifyChat(m);
   }
   r.reverse();credit.append(r.getTargetUserId(),10,"APPEAL_RESTORE",a.getId());
  }
  a.resolve(approved,resolution,now());audit(operator,"APPEAL_RESOLVE","APPEAL",id,resolution);notifyParties(r);return appealDto(a);
 }
 private Report lockReport(Long id){Report s=reports.findById(id).orElseThrow(()->new BusinessException("举报不存在"));credit.lockUsers(List.of(s.getTargetUserId(),s.getReporterId()));lockTarget(s.getTargetType(),s.getTargetId());Report r=reports.lockById(id).orElseThrow();em.refresh(r);return r;}
 private void lockTarget(String type,Long id){if("ITEM".equals(type))items.lockById(id).orElseThrow(()->new BusinessException("商品不存在"));else if("MESSAGE".equals(type)){ChatMessage m=messages.findById(id).orElseThrow(()->new BusinessException("消息不存在"));conversations.lockById(m.getConversation().getId()).orElseThrow();em.refresh(m);}}
 private String itemFingerprint(Item i){return i.getUpdatedAt()+"|"+i.getStatus()+"|"+i.getTitle()+"|"+i.getDescription()+"|"+i.getPrice()+"|"+i.getExpireAt()+"|"+i.getOffShelfReason()+"|"+i.getCategory().getId()+"|"+i.getCondition()+"|"+i.isNegotiable()+"|"+i.getImages().stream().map(ItemImage::getFileName).toList();}
 private void notifyChat(ChatMessage m){Conversation c=m.getConversation();events.changed(c.getBuyer().getId(),"CHAT_MESSAGE","/conversations/"+c.getId());events.changed(c.getSeller().getId(),"CHAT_MESSAGE","/conversations/"+c.getId());}
 private void notifyParties(Report r){events.changed(r.getReporterId(),"REPORT","/my/reports");events.changed(r.getTargetUserId(),"REPORT","/my/reports");}
 private void audit(Long operator,String action,String type,Long id,String note){User u=admin(operator);audits.save(new AuditLog(operator,u.getUsername(),action,type,id,note));}
 private User requireUser(Long id){if(id==null)throw new ForbiddenException("authentication-required","请登录");return users.findById(id).orElseThrow(()->new BusinessException("用户不存在"));}
 private User admin(Long id){User u=requireUser(id);if(!permissions.has(id,AdminPermission.SUPPORT))throw new ForbiddenException("ADMIN_PERMISSION_DENIED","缺少举报处理权限");return u;}
 private String text(String value,int max,String label){if(value==null||value.isBlank()||value.trim().length()>max)throw new BusinessException(label+"须为 1-"+max+" 个字符");return value.trim();}
 private LocalDateTime now(){return LocalDateTime.ofInstant(clock.instant(),ZoneId.of("Asia/Shanghai")).truncatedTo(ChronoUnit.MICROS);}
 private AppealDto appealDto(Appeal a){return new AppealDto(a.getId(),a.getReportId(),a.getUserId(),a.getContent(),a.getStatus(),a.getResolution(),a.getCreatedAt(),a.getHandledAt());}
 private ReportDto dto(Report r){String targetContent=null;
  if("ITEM".equals(r.getTargetType()))targetContent=items.findById(r.getTargetId()).map(Item::getTitle).orElse(null);
  else if("MESSAGE".equals(r.getTargetType()))targetContent=messages.findById(r.getTargetId()).map(m->"IMAGE".equals(m.getKind())?"图片消息":m.getContent()).orElse(null);
  else targetContent=users.findById(r.getTargetId()).map(User::getNickname).orElse(null);
  return new ReportDto(r.getId(),r.getTargetType(),r.getTargetId(),r.getTargetUserId(),r.getReporterId(),requireUser(r.getReporterId()).getNickname(),r.getReason(),r.getStatus(),r.getPriority(),r.getResolution(),r.getAction(),r.getEvidenceData()==null?null:"/api/reports/"+r.getId()+"/evidence",r.getCreatedAt(),r.getHandledAt(),appeals.findByReportId(r.getId()).map(this::appealDto).orElse(null),targetContent);
 }
}
