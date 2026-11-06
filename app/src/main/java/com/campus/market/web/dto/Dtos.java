package com.campus.market.web.dto;

import com.campus.market.domain.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 所有 REST 响应的数据形状。接口不直接返回 JPA 实体：实体带密码哈希、核销码哈希和懒加载关联，
 * 一旦被序列化就是泄露或 N+1；这里的 record 只含前端需要的字段，字段名即接口契约。
 * 枚举统一输出 {code, label}，前端不必再维护一份中文映射。
 */
public final class Dtos {
    private Dtos() {}

    public record Label(String code, String label) {
        static Label of(ItemStatus s) { return new Label(s.name(), s.getLabel()); }
        static Label of(ItemCondition c) { return new Label(c.name(), c.getLabel()); }
        static Label of(OrderStatus s) { return new Label(s.name(), s.getLabel()); }
    }

    public record Me(Long id, String username, String nickname, String role) {
        public static Me of(User u) { return new Me(u.getId(), u.getUsername(), u.getNickname(), u.getRole().name()); }
    }

    public record CategoryDto(Long id, String name, int sortOrder) {
        public static CategoryDto of(Category c) { return new CategoryDto(c.getId(), c.getName(), c.getSortOrder()); }
    }

    public record MeetupDto(Long id, String name, boolean enabled, int sortOrder) {
        public static MeetupDto of(MeetupPoint p) { return new MeetupDto(p.getId(), p.getName(), p.isEnabled(), p.getSortOrder()); }
    }

    public record AnnouncementDto(Long id, String title, String content, LocalDateTime createdAt) {
        public static AnnouncementDto of(Announcement a) {
            return new AnnouncementDto(a.getId(), a.getTitle(), a.getContent(), a.getCreatedAt());
        }
    }

    public record SellerDto(Long id, String nickname) {
        static SellerDto of(User u) { return new SellerDto(u.getId(), u.getNickname()); }
    }

    /** 列表卡片：不含描述全文。 */
    public record ItemCard(Long id, String title, BigDecimal price, Label condition, Label status, String category,
                           String cover, SellerDto seller, LocalDateTime createdAt) {
        public static ItemCard of(Item i) {
            return new ItemCard(i.getId(), i.getTitle(), i.getPrice(), Label.of(i.getCondition()), Label.of(i.getStatus()),
                    i.getCategory().getName(), i.getCoverFile(), SellerDto.of(i.getSeller()), i.getCreatedAt());
        }
    }

    public record ItemDetail(Long id, String title, String description, BigDecimal price, Label condition, Label status,
                             Long categoryId, String category, List<String> images, SellerDto seller,
                             String rejectReason, LocalDateTime createdAt, boolean owner, boolean favorited) {
        public static ItemDetail of(Item i, boolean owner, boolean favorited) {
            return new ItemDetail(i.getId(), i.getTitle(), i.getDescription(), i.getPrice(), Label.of(i.getCondition()),
                    Label.of(i.getStatus()), i.getCategory().getId(), i.getCategory().getName(),
                    i.getImages().stream().map(ItemImage::getFileName).toList(), SellerDto.of(i.getSeller()),
                    i.getRejectReason(), i.getCreatedAt(), owner, favorited);
        }
    }

    public record PageDto<T>(List<T> content, int page, int size, long total, int totalPages) {
        public static <T> PageDto<T> of(org.springframework.data.domain.Page<T> p) {
            return new PageDto<>(p.getContent(), p.getNumber(), p.getSize(), p.getTotalElements(), p.getTotalPages());
        }
    }

    public record CommentDto(Long id, SellerDto author, String content, String reply, LocalDateTime createdAt,
                             LocalDateTime repliedAt) {
        public static CommentDto of(Comment c) {
            return new CommentDto(c.getId(), SellerDto.of(c.getAuthor()), c.getContent(), c.getReply(), c.getCreatedAt(),
                    c.getRepliedAt());
        }
    }

    /**
     * 订单视图。viewerIsBuyer 决定对方联系方式取谁的；已取消/已退款订单不暴露联系方式。
     * hasVerifyCode 只告诉前端"买家是否生成过码"，码本身与哈希都不在这里。
     */
    public record OrderDto(Long id, String orderNo, Long itemId, String itemTitle, String itemCover, BigDecimal amount,
                           Label status, String cancelReason, String counterpart, String counterpartContact,
                           String meetupPoint, boolean hasVerifyCode, int verifyFailures, boolean verified,
                           LocalDateTime createdAt, LocalDateTime paidAt, LocalDateTime completedAt) {
        public static OrderDto of(TradeOrder o, boolean viewerIsBuyer) {
            User other = viewerIsBuyer ? o.getSeller() : o.getBuyer();
            boolean showContact = o.getStatus() != OrderStatus.CANCELLED && o.getStatus() != OrderStatus.REFUNDED;
            return new OrderDto(o.getId(), o.getOrderNo(), o.getItem().getId(), o.getItem().getTitle(),
                    o.getItem().getCoverFile(), o.getAmount(), Label.of(o.getStatus()),
                    o.getCancelReason() == null ? null : o.getCancelReason().getLabel(), other.getNickname(),
                    showContact ? other.getContact() : null, o.getMeetupPointName(), o.isHasVerifyCode(),
                    o.getVerifyFailures(), o.getVerifiedAt() != null, o.getCreatedAt(), o.getPaidAt(),
                    o.getCompletedAt());
        }
    }

    public record UserRow(Long id, String username, String nickname, String contact, String role, boolean enabled,
                          LocalDateTime createdAt) {
        public static UserRow of(User u) {
            return new UserRow(u.getId(), u.getUsername(), u.getNickname(), u.getContact(), u.getRole().name(),
                    u.isEnabled(), u.getCreatedAt());
        }
    }

    public record AuditRowDto(Long id, String operator, String action, String targetType, Long targetId, String detail,
                              LocalDateTime createdAt) {
        public static AuditRowDto of(AuditLog a) {
            return new AuditRowDto(a.getId(), a.getOperatorName(), a.getAction(), a.getTargetType(), a.getTargetId(),
                    a.getDetail(), a.getCreatedAt());
        }
    }
}
