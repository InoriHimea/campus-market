package com.campus.market.service;

import com.campus.market.domain.*;
import com.campus.market.repository.*;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 收藏与留言。 */
@Service
@Transactional
public class SocialService {

    private final FavoriteRepository favorites;
    private final CommentRepository comments;
    private final ItemRepository items;
    private final UserRepository users;
    private final ModerationService moderation;

    public SocialService(FavoriteRepository favorites, CommentRepository comments, ItemRepository items,
                         UserRepository users, ModerationService moderation) {
        this.favorites = favorites;
        this.comments = comments;
        this.items = items;
        this.users = users;
        this.moderation = moderation;
    }

    /** 收藏/取消收藏切换，返回切换后是否为已收藏。 */
    public boolean toggleFavorite(Long userId, Long itemId) {
        var existing = favorites.findByUserIdAndItemId(userId, itemId);
        if (existing.isPresent()) {
            favorites.delete(existing.get());
            return false;
        }
        Item item = publicItem(itemId);
        if (item.getSeller().getId().equals(userId)) {
            throw new BusinessException("不能收藏自己发布的商品");
        }
        favorites.save(new Favorite(users.getReferenceById(userId), item));
        return true;
    }

    @Transactional(readOnly = true)
    public boolean isFavorite(Long userId, Long itemId) {
        return userId != null && favorites.existsByUserIdAndItemId(userId, itemId);
    }

    @Transactional(readOnly = true)
    public List<Favorite> listFavorites(Long userId) {
        return favorites.findByUserIdOrderByCreatedAtDesc(userId);
    }

    public Comment addComment(Long userId, Long itemId, String content) {
        Item item = publicItem(itemId);
        String text = content == null ? "" : content.trim();
        if (text.isEmpty() || text.length() > 500) {
            throw new BusinessException("留言内容为 1-500 个字符");
        }
        var result = moderation.checkText(text);
        Comment c = new Comment(item, users.findById(userId).orElseThrow(() -> new BusinessException("用户不存在")), text);
        c.setModerationStatus(result.reviewable() ? "PENDING" : "APPROVED");
        c = comments.save(c);
        if (result.reviewable()) moderation.queueComment(c, false, result);
        return c;
    }

    /** 仅商品卖家可回复，且每条留言只能回复一次。 */
    public Comment reply(Long userId, Long commentId, String text) {
        Comment c = comments.lockById(commentId).orElseThrow(() -> new BusinessException("留言不存在"));
        if (!c.getItem().getSeller().getId().equals(userId)) {
            throw new BusinessException("只有该商品的卖家可以回复留言");
        }
        if (!"APPROVED".equals(c.getModerationStatus())) {
            throw new BusinessException("只有审核通过的留言可以回复");
        }
        if (c.getReply() != null) {
            throw new BusinessException("该留言已回复");
        }
        String t = text == null ? "" : text.trim();
        if (t.isEmpty() || t.length() > 500) {
            throw new BusinessException("回复内容为 1-500 个字符");
        }
        var result = moderation.checkText(t);
        c.reply(t);
        c.setReplyModerationStatus(result.reviewable() ? "PENDING" : "APPROVED");
        if (result.reviewable()) moderation.queueComment(c, true, result);
        return c;
    }

    @Transactional(readOnly = true)
    public Long itemIdOfComment(Long commentId) {
        return comments.findById(commentId).orElseThrow(() -> new BusinessException("留言不存在")).getItem().getId();
    }

    @Transactional(readOnly = true)
    public List<Comment> listComments(Long itemId, Long viewerId) {
        return comments.findByItemIdOrderByCreatedAtAsc(itemId).stream()
                .filter(c -> "APPROVED".equals(c.getModerationStatus())
                        || (viewerId != null && viewerId.equals(c.getAuthor().getId())))
                .toList();
    }

    private Item publicItem(Long itemId) {
        Item item = items.findById(itemId).orElseThrow(() -> new BusinessException("商品不存在"));
        if (!ItemService.isPublic(item.getStatus())) {
            throw new BusinessException("该商品当前不可操作");
        }
        return item;
    }
}
