package com.campus.market.service;

import com.campus.market.config.AppProperties;
import com.campus.market.domain.*;
import com.campus.market.integration.ContentReviewer;
import com.campus.market.integration.ContentReviewer.*;
import com.campus.market.repository.*;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import java.time.*;
import java.util.*;
import org.springframework.data.domain.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Database rules enforce writes; queue evidence is a submission-time snapshot. */
@Service
@Transactional
public class ModerationService {
    private final ContentReviewer reviewer;
    private final ReviewQueueRepository queue;
    private final SensitiveWordRepository words;
    private final ItemRepository items;
    private final CommentRepository comments;
    private final AuditLogRepository audits;
    private final UserRepository users;
    private final ObjectMapper json;
    private final EntityManager em;
    private final AppProperties props;
    private final Clock clock;
    private final ChatMessageRepository messages;
    private final ConversationRepository conversations;
    private final TradingEvents events;
    private final ReviewRepository reviews;
    private final AdminPermissionService permissions;

    public ModerationService(ContentReviewer reviewer, ReviewQueueRepository queue, SensitiveWordRepository words,
                             ItemRepository items, CommentRepository comments, AuditLogRepository audits,
                             UserRepository users, ObjectMapper json, EntityManager em, AppProperties props, Clock clock,
                             ChatMessageRepository messages, ConversationRepository conversations, TradingEvents events, ReviewRepository reviews,
                             AdminPermissionService permissions) {
        this.reviewer=reviewer; this.queue=queue; this.words=words; this.items=items; this.comments=comments;
        this.audits=audits; this.users=users; this.json=json; this.em=em; this.props=props; this.clock=clock;
        this.messages=messages; this.conversations=conversations; this.events=events;
        this.reviews=reviews;
        this.permissions=permissions;
    }

    public ReviewResult checkText(String text) {
        ReviewResult result = reviewer.reviewText(text);
        if (result.hits().stream().anyMatch(h -> h.risk() == Risk.HIGH)) throw new ContentBlockedException(result.hits());
        return result;
    }

    public void queueItem(Item item, ReviewResult text) {
        List<Hit> hits = new ArrayList<>(text.hits());
        List<String> images = item.getImages().stream().map(ItemImage::getFileName).toList();
        Risk risk = text.verdict();
        if (!images.isEmpty()) {
            hits.add(new Hit("IMAGE_MANUAL_REVIEW", "图片内容识别未实现；图片须人工审核，无 OCR 或模型判定", Risk.UNKNOWN));
            risk = Risk.UNKNOWN;
        }
        if (!hits.isEmpty()) queue.save(new ReviewEntry("ITEM", item.getId(), item.getId(), item.getTitle(),
                item.getDescription(), encode(images), risk.name(), encode(hits)));
    }

    public void queueComment(Comment c, boolean reply, ReviewResult result) {
        queue.save(new ReviewEntry(reply ? "REPLY" : "COMMENT", c.getId(), c.getItem().getId(),
                c.getItem().getTitle(), reply ? c.getReply() : c.getContent(), "[]", result.verdict().name(), encode(result.hits())));
    }

    public void queueMessage(ChatMessage message, ReviewResult result) {
        List<Hit> hits = result == null ? List.of(new Hit("IMAGE_MANUAL_REVIEW", "私聊图片内容未知，须人工审核", Risk.UNKNOWN)) : result.hits();
        Item item = message.getConversation().getItem();
        queue.save(new ReviewEntry("MESSAGE", message.getId(), item.getId(), item.getTitle(),
                message.getContent() == null ? "私聊图片（仅此附件）" : message.getContent(), "[]",
                result == null ? "UNKNOWN" : result.verdict().name(), encode(hits)));
    }

    public void queueReview(Review review, ReviewResult result) {
        TradeOrder order=review.getOrder(); Item item=order.getItem();
        ReviewEntry entry=new ReviewEntry("REVIEW",review.getId(),item.getId(),item.getTitle(),
                encode(Map.of("rating",review.getRating(),"tags",review.getTags(),"content",review.getContent())),"[]",result.verdict().name(),encode(result.hits()));
        entry.setOrderId(order.getId());queue.save(entry);
    }

    private void decideReview(Long operator,ReviewEntry snapshot,boolean approve,String reason) {
        Review review=reviews.lockById(snapshot.getTargetId()).orElseThrow(()->new BusinessException("评价不存在"));
        em.refresh(review);ReviewEntry row=queue.lockById(snapshot.getId()).orElseThrow();em.refresh(row);
        if(!"PENDING".equals(row.getStatus())||!"PENDING".equals(review.getModerationStatus()))throw new BusinessException("该审核记录已处理");
        review.setModerationStatus(approve?"APPROVED":"REJECTED");row.resolve(approve?"APPROVED":"REJECTED",reason,now());
        audit(operator,approve?"MODERATION_APPROVE":"MODERATION_REJECT","REVIEW",review.getId(),reason);
    }

    public ChatService.Image queuedImage(Long viewerId, Long queueId) {
        if (!permissions.has(viewerId, AdminPermission.REVIEW)) throw new ForbiddenException("ADMIN_PERMISSION_DENIED", "缺少内容审核权限");
        ReviewEntry row = queue.findById(queueId).orElseThrow(() -> new ForbiddenException("not-review-image", "无权访问审核图片"));
        if (!"MESSAGE".equals(row.getTargetType())) throw new ForbiddenException("not-review-image", "无权访问审核图片");
        ChatMessage message = messages.findById(row.getTargetId()).orElseThrow(() -> new ForbiddenException("not-review-image", "无权访问审核图片"));
        if (!"IMAGE".equals(message.getKind())) throw new ForbiddenException("not-review-image", "无权访问审核图片");
        return new ChatService.Image(message.getImageData(), message.getImageType());
    }

    private void decideMessage(Long operator, ReviewEntry snapshot, boolean approve, String reason) {
        ChatMessage message = messages.findById(snapshot.getTargetId()).orElseThrow(() -> new BusinessException("消息不存在"));
        Conversation conversation = conversations.lockById(message.getConversation().getId()).orElseThrow();
        em.refresh(message);
        ReviewEntry row = queue.lockById(snapshot.getId()).orElseThrow();
        em.refresh(row);
        if (!"PENDING".equals(row.getStatus()) || !"PENDING".equals(message.getModerationStatus())) throw new BusinessException("该审核记录已处理");
        message.moderate(approve);
        if (approve) {
            // Append, never reveal an old ID behind a recipient's committed scan cursor.
            messages.saveAndFlush(message.approvedCopy(now()));
            conversation.touch(now());
            events.changed(conversation.other(message.getSenderId()), "CHAT_MESSAGE", "/conversations/" + conversation.getId());
        }
        row.resolve(approve ? "APPROVED" : "REJECTED", reason, now());
        audit(operator, approve ? "MODERATION_APPROVE" : "MODERATION_REJECT", "MESSAGE", message.getId(), reason);
    }

    /** Caller holds the item lock; all item decisions use item -> queue lock order. */
    public void supersedeItem(Long id) {
        for (ReviewEntry row : queue.lockPending("ITEM", id)) row.resolve("SUPERSEDED", "商品内容或状态已变更", now());
    }

    public void decideItem(Item item, boolean approve, String reason) {
        if (item.getStatus() != ItemStatus.PENDING) throw new BusinessException("该商品不在待审核状态");
        applyItem(item, approve, reason);
        for (ReviewEntry row : queue.lockPending("ITEM", item.getId())) row.resolve(approve ? "APPROVED" : "REJECTED", reason, now());
    }

    private void applyItem(Item item, boolean approve, String reason) {
        // 审核结论只对当下未被处置的卖家生效：资格被取消或账号被禁用后，排队中的商品不能再被批准上架。
        // 只判断这两种撤销状态，不要求重新满足发布前置条件：V5 之前的历史商品的卖家没有认证记录，仍应可审。
        User seller = item.getSeller();
        if (approve && (!seller.isEnabled() || seller.getSellerStatus() == SellerStatus.SUSPENDED)) {
            throw new BusinessException("卖家已被禁用或卖家资格已取消，不能审核通过");
        }
        item.setStatus(approve ? ItemStatus.ON_SALE : ItemStatus.REJECTED);
        item.setRejectReason(approve ? null : reason);
        item.setUpdatedAt(now());
        item.setExpireAt(approve ? now().plus(props.getItem().getLifetime()) : null);
        item.setOffShelfReason(null);
    }

    public void decide(Long operator, Long id, boolean approve, String reason) {
        if (!approve) reason = requireReason(reason);
        ReviewEntry snapshot = queue.findById(id).orElseThrow(() -> new BusinessException("审核记录不存在"));
        if ("REVIEW".equals(snapshot.getTargetType())) { decideReview(operator,snapshot,approve,reason); return; }
        if ("MESSAGE".equals(snapshot.getTargetType())) {
            decideMessage(operator, snapshot, approve, reason);
            return;
        }
        Item item = items.lockById(snapshot.getItemId()).orElseThrow(() -> new BusinessException("商品不存在"));
        Comment comment = "ITEM".equals(snapshot.getTargetType()) ? null : comments.lockById(snapshot.getTargetId())
                .orElseThrow(() -> new BusinessException("留言不存在"));
        ReviewEntry row = queue.lockById(id).orElseThrow(() -> new BusinessException("审核记录不存在"));
        em.refresh(row);
        if (!"PENDING".equals(row.getStatus())) throw new BusinessException("该审核记录已处理或已过期");
        if (comment == null) {
            if (item.getStatus() != ItemStatus.PENDING) throw new BusinessException("该商品不在待审核状态");
            applyItem(item, approve, reason);
        } else if ("COMMENT".equals(row.getTargetType())) {
            if (!"PENDING".equals(comment.getModerationStatus())) throw new BusinessException("留言已处理");
            comment.setModerationStatus(approve ? "APPROVED" : "REJECTED");
        } else {
            if (!"PENDING".equals(comment.getReplyModerationStatus())) throw new BusinessException("回复已处理");
            comment.setReplyModerationStatus(approve ? "APPROVED" : "REJECTED");
        }
        row.resolve(approve ? "APPROVED" : "REJECTED", reason, now());
        audit(operator, approve ? "MODERATION_APPROVE" : "MODERATION_REJECT", row.getTargetType(), row.getTargetId(), reason);
    }

    @Transactional(readOnly=true)
    public List<SensitiveWord> words() { return words.findAllByOrderByIdAsc(); }

    public SensitiveWord saveWord(Long operator, Long id, String word, String strategy, Boolean enabled) {
        if (word == null || word.isBlank() || word.trim().length() > 100 || !("BLOCK".equals(strategy) || "REVIEW".equals(strategy)))
            throw new BusinessException("词条须为 1-100 个字符，策略须为 BLOCK 或 REVIEW");
        if (id != null && enabled == null) throw new BusinessException("请提供词条启用状态");
        if (words.existsByWordIgnoreCaseAndIdNot(word.trim(), id == null ? -1L : id)) throw new BusinessException("词条已存在");
        SensitiveWord row = id == null ? new SensitiveWord() : words.findById(id).orElseThrow(() -> new BusinessException("词条不存在"));
        row.setWord(word.trim()); row.setStrategy(strategy); row.setEnabled(id == null || Boolean.TRUE.equals(enabled));
        words.saveAndFlush(row);
        audit(operator, id == null ? "MODERATION_WORD_CREATE" : "MODERATION_WORD_UPDATE", "SENSITIVE_WORD", row.getId(), row.getWord() + "：" + strategy);
        return row;
    }

    public void deleteWord(Long operator, Long id) {
        SensitiveWord row = words.findById(id).orElseThrow(() -> new BusinessException("词条不存在"));
        String word = row.getWord(); words.delete(row);
        audit(operator, "MODERATION_WORD_DELETE", "SENSITIVE_WORD", id, word);
    }

    public record ReviewRow(Long id, String targetType, Long targetId, Long itemId, String title, String content,
                            List<String> images, String risk, List<Hit> hits, String status,
                            LocalDateTime createdAt, LocalDateTime reviewedAt, String reason, String imageUrl, Long orderId) {}

    @Transactional(readOnly=true)
    public Page<ReviewRow> page(int page, String status) {
        if (!Set.of("PENDING","APPROVED","REJECTED","SUPERSEDED").contains(status)) throw new BusinessException("审核状态不正确");
        return queue.findByStatusOrderByCreatedAtAscIdAsc(status, PageRequest.of(Math.max(page,0), 10)).map(this::row);
    }

    private ReviewRow row(ReviewEntry e) {
        try {
            return new ReviewRow(e.getId(), e.getTargetType(), e.getTargetId(), e.getItemId(), e.getTitle(), e.getContent(),
                    json.readValue(e.getImages(), new TypeReference<List<String>>() {}), e.getRisk(),
                    json.readValue(e.getHits(), new TypeReference<List<Hit>>() {}), e.getStatus(), e.getCreatedAt(), e.getReviewedAt(), e.getReason(),
                    "MESSAGE".equals(e.getTargetType()) && messages.findById(e.getTargetId()).map(m -> "IMAGE".equals(m.getKind())).orElse(false)
                            ? "/api/admin/moderation/queue/" + e.getId() + "/image" : null, e.getOrderId());
        } catch (JsonProcessingException ex) { throw new IllegalStateException("审核证据损坏", ex); }
    }
    private String encode(Object value) {
        try { return json.writeValueAsString(value); }
        catch (JsonProcessingException ex) { throw new IllegalStateException("无法保存审核证据", ex); }
    }
    private String requireReason(String reason) {
        if (reason == null || reason.isBlank() || reason.trim().length() > 200) throw new BusinessException("驳回理由须为 1-200 个字符");
        return reason.trim();
    }
    private void audit(Long operator, String action, String type, Long id, String detail) {
        User user = users.findById(operator).orElseThrow(() -> new BusinessException("操作人不存在"));
        audits.save(new AuditLog(operator, user.getUsername(), action, type, id, detail));
    }
    private LocalDateTime now() { return LocalDateTime.ofInstant(clock.instant(), ZoneId.of("Asia/Shanghai")); }
}
