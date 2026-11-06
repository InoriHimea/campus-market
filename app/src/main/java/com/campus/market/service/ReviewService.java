package com.campus.market.service;

import com.campus.market.domain.*;
import com.campus.market.integration.ContentReviewer.ReviewResult;
import com.campus.market.repository.*;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.*;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class ReviewService {
    public record ReviewDto(Long id, Long orderId, Long fromUserId, Long toUserId, String fromNickname,
                            int rating, List<String> tags, String content, LocalDateTime createdAt,
                            LocalDateTime visibleAt, String moderationStatus) {}
    private final ReviewRepository reviews;
    private final OrderRepository orders;
    private final ModerationService moderation;
    private final CreditService credit;
    private final ObjectMapper json;
    private final Clock clock;

    public ReviewService(ReviewRepository reviews, OrderRepository orders, ModerationService moderation,
                         CreditService credit, ObjectMapper json, Clock clock) {
        this.reviews = reviews; this.orders = orders; this.moderation = moderation;
        this.credit = credit; this.json = json; this.clock = clock;
    }

    public ReviewDto submit(Long userId, Long orderId, int rating, List<String> tags, String content) {
        TradeOrder snapshot = requireParticipant(userId, orderId);
        credit.lockUsers(List.of(snapshot.getBuyer().getId(), snapshot.getSeller().getId()));
        TradeOrder order = orders.lockById(orderId).orElseThrow(() -> new BusinessException("订单不存在"));
        if (reviews.existsByOrderIdAndFromUserId(orderId, userId)) throw new BusinessException("你已评价过该订单");
        if (rating < 1 || rating > 5 || tags == null || tags.stream().anyMatch(Objects::isNull)
                || content == null || content.length() > 2000) throw new BusinessException("评价参数不正确");
        ReviewResult result = moderation.checkText(content + "\n" + String.join("\n", tags));
        boolean buyer = order.getBuyer().getId().equals(userId);
        Review review = reviews.saveAndFlush(new Review(order, buyer ? order.getBuyer() : order.getSeller(),
                buyer ? order.getSeller() : order.getBuyer(), rating, encode(tags), content,
                result.hits().isEmpty() ? "APPROVED" : "PENDING", now()));
        if (!result.hits().isEmpty()) moderation.queueReview(review, result);
        return dto(review, visibleAt(review, reviews.findByOrderIdOrderByCreatedAtAscIdAsc(orderId)));
    }

    @Transactional(readOnly = true)
    public List<ReviewDto> forOrder(Long userId, Long orderId) {
        requireParticipant(userId, orderId);
        return visible(reviews.findByOrderIdOrderByCreatedAtAscIdAsc(orderId), userId, new HashMap<>());
    }

    @Transactional(readOnly = true)
    public List<ReviewDto> forUser(Long userId) {
        return visible(reviews.findByToUserIdOrderByCreatedAtDescIdDesc(userId), null, new HashMap<>());
    }

    private List<ReviewDto> visible(List<Review> candidates, Long viewerId, Map<Long, List<Review>> byOrder) {
        LocalDateTime now = now();
        List<ReviewDto> result = new ArrayList<>();
        for (Review review : candidates) {
            List<Review> pair = byOrder.computeIfAbsent(review.getOrder().getId(), reviews::findByOrderIdOrderByCreatedAtAscIdAsc);
            LocalDateTime visibleAt = visibleAt(review, pair);
            if (review.getFromUser().getId().equals(viewerId)
                    || ("APPROVED".equals(review.getModerationStatus()) && !now.isBefore(visibleAt))) {
                result.add(dto(review, visibleAt));
            }
        }
        return result;
    }

    private TradeOrder requireParticipant(Long userId, Long orderId) {
        TradeOrder order = orders.findById(orderId).orElseThrow(() -> new BusinessException("订单不存在"));
        if (userId == null || (!order.getBuyer().getId().equals(userId) && !order.getSeller().getId().equals(userId)))
            throw new ForbiddenException("not-order-participant", "仅订单双方可以查看或提交评价");
        if (order.getStatus() != OrderStatus.COMPLETED) throw new BusinessException("仅已完成订单可以查看或提交评价");
        return order;
    }

    private LocalDateTime visibleAt(Review review, List<Review> pair) {
        if (pair.size() == 2) return pair.stream().map(Review::getCreatedAt).max(LocalDateTime::compareTo).orElseThrow();
        return review.getCreatedAt().plusDays(7);
    }

    private ReviewDto dto(Review review, LocalDateTime visibleAt) {
        try {
            return new ReviewDto(review.getId(), review.getOrder().getId(), review.getFromUser().getId(),
                    review.getToUser().getId(), review.getFromUser().getNickname(), review.getRating(),
                    json.readValue(review.getTags(), new TypeReference<List<String>>() {}), review.getContent(),
                    review.getCreatedAt(), visibleAt, review.getModerationStatus());
        } catch (JsonProcessingException ex) { throw new IllegalStateException("评价标签数据损坏", ex); }
    }
    private String encode(List<String> tags) {
        try { return json.writeValueAsString(tags); }
        catch (JsonProcessingException ex) { throw new IllegalStateException("无法保存评价标签", ex); }
    }
    private LocalDateTime now() { return LocalDateTime.ofInstant(clock.instant(), ZoneId.of("Asia/Shanghai")); }
}
