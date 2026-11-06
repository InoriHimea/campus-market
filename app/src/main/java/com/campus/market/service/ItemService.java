package com.campus.market.service;

import com.campus.market.domain.*;
import com.campus.market.repository.*;
import jakarta.persistence.criteria.Predicate;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
@Transactional
public class ItemService {

    public static final int PAGE_SIZE = 8;
    /** 允许卖家编辑的状态；编辑后回到待审核。LOCKED/SOLD 有订单关联，不可编辑。 */
    private static final Set<ItemStatus> EDITABLE = EnumSet.of(
            ItemStatus.PENDING, ItemStatus.ON_SALE, ItemStatus.REJECTED, ItemStatus.OFF_SHELF);
    /** 公开可见(任何人可打开详情页)的状态。 */
    private static final Set<ItemStatus> PUBLIC = EnumSet.of(ItemStatus.ON_SALE, ItemStatus.LOCKED, ItemStatus.SOLD);

    private final ItemRepository items;
    private final UserRepository users;
    private final CategoryRepository categories;
    private final ImageStorageService storage;

    public ItemService(ItemRepository items, UserRepository users, CategoryRepository categories,
                       ImageStorageService storage) {
        this.items = items;
        this.users = users;
        this.categories = categories;
        this.storage = storage;
    }

    /** 发布商品：保存后状态为 PENDING，等待管理员审核。图片 1-3 张。 */
    public Item publish(Long sellerId, String title, String description, BigDecimal price, Long categoryId,
                        ItemCondition condition, List<MultipartFile> files) {
        List<String> names = storage.storeAll(files);
        try {
            if (names.isEmpty()) {
                throw new BusinessException("请至少上传 1 张商品图片");
            }
            Item item = new Item();
            item.setSeller(users.findById(sellerId).orElseThrow(() -> new BusinessException("用户不存在")));
            fill(item, title, description, price, categoryId, condition);
            item.setStatus(ItemStatus.PENDING);
            for (int i = 0; i < names.size(); i++) {
                item.getImages().add(new ItemImage(item, names.get(i), i));
            }
            return items.save(item);
        } catch (RuntimeException e) {
            storage.deleteQuietly(names);
            throw e;
        }
    }

    /** 编辑商品(仅卖家本人)。成功后重新进入待审核；若上传了新图片则整体替换旧图片。 */
    public Item edit(Long sellerId, Long itemId, String title, String description, BigDecimal price,
                     Long categoryId, ItemCondition condition, List<MultipartFile> files) {
        Item item = getOwned(sellerId, itemId);
        if (!EDITABLE.contains(item.getStatus())) {
            throw new BusinessException("当前状态的商品不能编辑");
        }
        // 先做条件更新占住状态，防止编辑与并发下单交错：商品若已被锁定则更新 0 行
        if (items.transition(itemId, item.getStatus(), ItemStatus.PENDING, LocalDateTime.now()) == 0) {
            throw new BusinessException("商品状态已变化，请刷新后重试");
        }
        Item fresh = items.findById(itemId).orElseThrow();
        List<String> newNames = storage.storeAll(files);
        List<String> oldNames = new ArrayList<>();
        try {
            fill(fresh, title, description, price, categoryId, condition);
            fresh.setRejectReason(null);
            if (!newNames.isEmpty()) {
                fresh.getImages().forEach(img -> oldNames.add(img.getFileName()));
                fresh.getImages().clear();
                for (int i = 0; i < newNames.size(); i++) {
                    fresh.getImages().add(new ItemImage(fresh, newNames.get(i), i));
                }
            }
            fresh.setUpdatedAt(LocalDateTime.now());
            Item saved = items.save(fresh);
            items.flush();
            storage.deleteQuietly(oldNames);
            return saved;
        } catch (RuntimeException e) {
            storage.deleteQuietly(newNames);
            throw e;
        }
    }

    private void fill(Item item, String title, String description, BigDecimal price, Long categoryId,
                      ItemCondition condition) {
        Category category = categories.findById(categoryId).orElseThrow(() -> new BusinessException("分类不存在"));
        if (price == null || price.signum() <= 0) {
            throw new BusinessException("价格必须大于 0");
        }
        item.setTitle(title.trim());
        item.setDescription(description.trim());
        item.setPrice(price.setScale(2, java.math.RoundingMode.HALF_UP));
        item.setCategory(category);
        item.setCondition(condition);
    }

    /** 卖家下架：待审核/在售/驳回 -> 已下架。交易中(LOCKED)的商品不能下架。 */
    public void offShelf(Long sellerId, Long itemId) {
        Item item = getOwned(sellerId, itemId);
        ItemStatus from = item.getStatus();
        if (from != ItemStatus.ON_SALE && from != ItemStatus.PENDING && from != ItemStatus.REJECTED) {
            throw new BusinessException("当前状态的商品不能下架");
        }
        if (items.transition(itemId, from, ItemStatus.OFF_SHELF, LocalDateTime.now()) == 0) {
            throw new BusinessException("商品状态已变化(可能刚被下单)，请刷新后重试");
        }
    }

    /** 管理员审核通过：待审核 -> 在售。 */
    public void approve(Long itemId) {
        if (items.transitionWithReason(itemId, ItemStatus.PENDING, ItemStatus.ON_SALE, null, LocalDateTime.now()) == 0) {
            throw new BusinessException("该商品不在待审核状态");
        }
    }

    /** 管理员审核驳回：待审核 -> 审核驳回，必须填写理由。 */
    public void reject(Long itemId, String reason) {
        if (reason == null || reason.isBlank()) {
            throw new BusinessException("驳回必须填写理由");
        }
        if (items.transitionWithReason(itemId, ItemStatus.PENDING, ItemStatus.REJECTED, reason.trim(),
                LocalDateTime.now()) == 0) {
            throw new BusinessException("该商品不在待审核状态");
        }
    }

    @Transactional(readOnly = true)
    public Page<Item> pendingPage(int page) {
        return items.findByStatusOrderByCreatedAtAsc(ItemStatus.PENDING, PageRequest.of(Math.max(page, 0), 10));
    }

    @Transactional(readOnly = true)
    public List<Item> listBySeller(Long sellerId) {
        return items.findBySellerIdOrderByCreatedAtDesc(sellerId);
    }

    /** 首页搜索：只展示在售商品；分类、关键字(标题/描述)、价格区间、排序、分页。 */
    @Transactional(readOnly = true)
    public Page<Item> search(Long categoryId, String keyword, BigDecimal min, BigDecimal max, String sort, int page) {
        Specification<Item> spec = (root, query, cb) -> {
            List<Predicate> ps = new ArrayList<>();
            ps.add(cb.equal(root.get("status"), ItemStatus.ON_SALE));
            if (categoryId != null) {
                ps.add(cb.equal(root.get("category").get("id"), categoryId));
            }
            if (keyword != null && !keyword.isBlank()) {
                String like = "%" + escapeLike(keyword.trim().toLowerCase()) + "%";
                ps.add(cb.or(cb.like(cb.lower(root.get("title")), like, '\\'),
                        cb.like(cb.lower(root.get("description")), like, '\\')));
            }
            if (min != null) {
                ps.add(cb.greaterThanOrEqualTo(root.get("price"), min));
            }
            if (max != null) {
                ps.add(cb.lessThanOrEqualTo(root.get("price"), max));
            }
            return cb.and(ps.toArray(Predicate[]::new));
        };
        Sort order = switch (sort == null ? "" : sort) {
            case "price_asc" -> Sort.by("price").ascending().and(Sort.by("id").descending());
            case "price_desc" -> Sort.by("price").descending().and(Sort.by("id").descending());
            default -> Sort.by("createdAt").descending().and(Sort.by("id").descending());
        };
        return items.findAll(spec, PageRequest.of(Math.max(page, 0), PAGE_SIZE, order));
    }

    private static String escapeLike(String s) {
        return s.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    /** 详情：公开状态任何人可看；待审核/驳回/下架仅卖家本人或管理员可看。 */
    @Transactional(readOnly = true)
    public Item getVisible(Long itemId, Long viewerId, boolean admin) {
        Item item = items.findById(itemId).orElseThrow(() -> new ItemNotFoundException());
        if (PUBLIC.contains(item.getStatus()) || admin
                || (viewerId != null && viewerId.equals(item.getSeller().getId()))) {
            return item;
        }
        throw new ItemNotFoundException();
    }

    @Transactional(readOnly = true)
    public Item getOwned(Long sellerId, Long itemId) {
        Item item = items.findById(itemId).orElseThrow(() -> new ItemNotFoundException());
        if (!item.getSeller().getId().equals(sellerId)) {
            throw new BusinessException("只能操作自己发布的商品");
        }
        return item;
    }

    public static boolean isPublic(ItemStatus s) { return PUBLIC.contains(s); }

    public static class ItemNotFoundException extends RuntimeException {
        public ItemNotFoundException() { super("商品不存在或不可见"); }
    }
}
