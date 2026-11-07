package com.campus.market.service;

import com.campus.market.domain.*;
import com.campus.market.repository.*;
import jakarta.persistence.criteria.Predicate;
import java.math.BigDecimal;
import com.campus.market.config.AppProperties;
import java.time.Clock;
import java.time.ZoneId;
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
            ItemStatus.DRAFT, ItemStatus.PENDING, ItemStatus.ON_SALE, ItemStatus.REJECTED, ItemStatus.OFF_SHELF);
    /** 公开可见(任何人可打开详情页)的状态。 */
    private static final Set<ItemStatus> PUBLIC = EnumSet.of(ItemStatus.ON_SALE, ItemStatus.LOCKED, ItemStatus.SOLD);
    /** 卖家失去发布资格时要撤下的状态。LOCKED/SOLD 关联订单，按交易规则结束，不在这里改动。 */
    private static final Set<ItemStatus> WITHDRAWABLE = EnumSet.of(ItemStatus.ON_SALE, ItemStatus.PENDING);

    private final ItemRepository items;
    private final UserRepository users;
    private final CategoryRepository categories;
    private final ImageStorageService storage;
    private final AppProperties props;
    private final Clock clock;
    private final ItemPriceHistoryRepository prices;
    private final ItemRefreshLogRepository refreshes;
    private final FavoriteRepository favorites;
    private final NotificationService notifications;
    private final ModerationService moderation;
    private final AdminPermissionService permissions;
    @jakarta.persistence.PersistenceContext
    private jakarta.persistence.EntityManager em;

    public ItemService(ItemRepository items, UserRepository users, CategoryRepository categories,
                       ImageStorageService storage, AppProperties props, Clock clock,
                       ItemPriceHistoryRepository prices, ItemRefreshLogRepository refreshes,
                       FavoriteRepository favorites, NotificationService notifications, ModerationService moderation,
                       AdminPermissionService permissions) {
        this.items = items;
        this.users = users;
        this.categories = categories;
        this.storage = storage;
        this.props = props;
        this.clock = clock;
        this.prices = prices;
        this.refreshes = refreshes;
        this.favorites = favorites;
        this.notifications = notifications;
        this.moderation = moderation;
        this.permissions = permissions;
    }

    /** 保存完整资料；仅草稿允许没有图片。 */
    public Item publish(Long sellerId, String title, String description, BigDecimal price, Long categoryId,
                        ItemCondition condition, List<MultipartFile> files, boolean draft, boolean negotiable) {
        User seller = users.findById(sellerId).orElseThrow(() -> new BusinessException("用户不存在"));
        requirePublishPermission(seller);
        var review = moderation.checkText((title == null ? "" : title) + "\n" + (description == null ? "" : description));
        List<String> names = storage.storeAll(files);
        try {
            if (!draft && names.isEmpty()) {
                throw new BusinessException("请至少上传 1 张商品图片");
            }
            Item item = new Item();
            item.setSeller(seller);
            fill(item, title, description, price, categoryId, condition);
            item.setOriginPrice(item.getPrice());
            item.setNegotiable(negotiable);
            item.setStatus(draft ? ItemStatus.DRAFT : ItemStatus.PENDING);
            for (int i = 0; i < names.size(); i++) {
                item.getImages().add(new ItemImage(item, names.get(i), i));
            }
            Item saved = items.saveAndFlush(item);
            if (!draft) moderation.queueItem(saved, review);
            return saved;
        } catch (RuntimeException e) {
            storage.deleteQuietly(names);
            throw e;
        }
    }

    /** 编辑商品(仅卖家本人)。成功后重新进入待审核；若上传了新图片则整体替换旧图片。 */
    public Item edit(Long sellerId, Long itemId, String title, String description, BigDecimal price,
                     Long categoryId, ItemCondition condition, List<MultipartFile> files, boolean draft, boolean negotiable) {
        Item item = ownedLocked(sellerId, itemId);
        // 编辑会重新进入待审核队列，等同于一次发布；被取消资格的卖家不能借此把商品重新推上去。
        requirePublishPermission(item.getSeller());
        if (!EDITABLE.contains(item.getStatus())) {
            throw new BusinessException("当前状态的商品不能编辑");
        }
        var review = moderation.checkText((title == null ? "" : title) + "\n" + (description == null ? "" : description));
        Item fresh = item;
        List<String> newNames = storage.storeAll(files);
        List<String> oldNames = new ArrayList<>();
        try {
            if (!draft && newNames.isEmpty() && fresh.getImages().isEmpty()) {
                throw new BusinessException("请至少上传 1 张商品图片");
            }
            BigDecimal oldPrice = fresh.getPrice();
            fill(fresh, title, description, price, categoryId, condition);
            recordPriceChange(fresh, oldPrice);
            fresh.setNegotiable(negotiable);
            fresh.setStatus(draft ? ItemStatus.DRAFT : ItemStatus.PENDING);
            fresh.setExpireAt(null);
            fresh.setOffShelfReason(null);
            fresh.setRejectReason(null);
            if (!newNames.isEmpty()) {
                fresh.getImages().forEach(img -> oldNames.add(img.getFileName()));
                fresh.getImages().clear();
                for (int i = 0; i < newNames.size(); i++) {
                    fresh.getImages().add(new ItemImage(fresh, newNames.get(i), i));
                }
            }
            fresh.setUpdatedAt(now());
            Item saved = items.save(fresh);
            items.flush();
            moderation.supersedeItem(saved.getId());
            if (!draft) moderation.queueItem(saved, review);
            storage.deleteQuietly(oldNames);
            return saved;
        } catch (RuntimeException e) {
            storage.deleteQuietly(newNames);
            throw e;
        }
    }

    private void fill(Item item, String title, String description, BigDecimal price, Long categoryId,
                      ItemCondition condition) {
        if (title == null || title.isBlank() || title.trim().length() > 80
                || description == null || description.isBlank() || description.trim().length() > 2000
                || condition == null) {
            throw new BusinessException("请填写完整商品资料");
        }
        Category category = categories.findById(categoryId).orElseThrow(() -> new BusinessException("分类不存在"));
        if (price == null || price.compareTo(new BigDecimal("0.01")) < 0
                || price.compareTo(new BigDecimal("99999999.99")) > 0) {
            throw new BusinessException("价格必须大于 0");
        }
        item.setTitle(title.trim());
        item.setDescription(description.trim());
        item.setPrice(price.setScale(2, java.math.RoundingMode.HALF_UP));
        item.setCategory(category);
        item.setCondition(condition);
    }

    public Item publishDraft(Long sellerId, Long itemId) {
        Item item = ownedLocked(sellerId, itemId);
        requirePublishPermission(item.getSeller());
        if (item.getStatus() != ItemStatus.DRAFT) throw new BusinessException("只有草稿可以提交审核");
        if (item.getImages().isEmpty() || item.getImages().size() > 3) {
            throw new BusinessException("发布需要 1-3 张商品图片");
        }
        var review = moderation.checkText(item.getTitle() + "\n" + item.getDescription());
        moderation.supersedeItem(itemId);
        item.setStatus(ItemStatus.PENDING);
        item.setUpdatedAt(now());
        moderation.queueItem(item, review);
        return item;
    }

    public Item refresh(Long sellerId, Long itemId) {
        // Seller row serializes the aggregate quota across different items and application instances.
        User seller = users.lockById(sellerId).orElseThrow(() -> new BusinessException("用户不存在"));
        requirePublishPermission(seller);
        Item item = ownedLocked(sellerId, itemId);
        requireOnSale(item);
        LocalDateTime now = now();
        LocalDateTime start = now.toLocalDate().atStartOfDay();
        if (refreshes.countByUserIdAndCreatedAtGreaterThanEqualAndCreatedAtLessThan(sellerId, start, start.plusDays(1))
                >= props.getItem().getDailyRefreshLimit()) {
            throw new BusinessException("今日擦亮次数已用完");
        }
        refreshes.save(new ItemRefreshLog(itemId, sellerId, now));
        item.setRefreshedAt(now);
        item.setUpdatedAt(now);
        return item;
    }

    public Item changePrice(Long sellerId, Long itemId, BigDecimal price) {
        Item item = ownedLocked(sellerId, itemId);
        requirePublishPermission(item.getSeller());
        requireOnSale(item);
        if (price == null || price.compareTo(new BigDecimal("0.01")) < 0
                || price.compareTo(new BigDecimal("99999999.99")) > 0) {
            throw new BusinessException("价格须在 0.01 至 99999999.99 元之间");
        }
        BigDecimal oldPrice = item.getPrice();
        item.setPrice(price.setScale(2, java.math.RoundingMode.HALF_UP));
        recordPriceChange(item, oldPrice);
        item.setUpdatedAt(now());
        return item;
    }

    private void recordPriceChange(Item item, BigDecimal oldPrice) {
        if (oldPrice.compareTo(item.getPrice()) == 0) return;
        if (item.getOriginPrice() == null) item.setOriginPrice(oldPrice);
        prices.save(new ItemPriceHistory(item.getId(), oldPrice, item.getPrice(), now()));
        if (item.getPrice().compareTo(oldPrice) < 0) {
            for (Long watcher : favorites.findWatcherIds(item.getId(), item.getSeller().getId())) {
                notifications.notify(watcher, Notification.Type.ITEM_PRICE_DROP, "收藏商品降价了",
                        item.getTitle() + "：¥" + oldPrice + " → ¥" + item.getPrice(), "/items/" + item.getId());
            }
        }
    }

    private void requireOnSale(Item item) {
        if (item.getStatus() != ItemStatus.ON_SALE) throw new BusinessException("只有在售商品可以操作");
    }

    private Item ownedLocked(Long sellerId, Long itemId) {
        Item item = items.lockById(itemId).orElseThrow(ItemNotFoundException::new);
        if (!item.getSeller().getId().equals(sellerId)) throw new BusinessException("只能操作自己发布的商品");
        return item;
    }

    private LocalDateTime now() { return LocalDateTime.ofInstant(clock.instant(), ZoneId.of("Asia/Shanghai")); }

    /** 卖家下架：待审核/在售/驳回 -> 已下架。交易中(LOCKED)的商品不能下架。 */
    public void offShelf(Long sellerId, Long itemId) {
        Item item = ownedLocked(sellerId, itemId);
        ItemStatus from = item.getStatus();
        if (from != ItemStatus.ON_SALE && from != ItemStatus.PENDING && from != ItemStatus.REJECTED) {
            throw new BusinessException("当前状态的商品不能下架");
        }
        moderation.supersedeItem(itemId);
        item.setStatus(ItemStatus.OFF_SHELF);
        item.setOffShelfReason("SELLER");
        item.setUpdatedAt(now());
    }

    /**
     * 撤下某卖家全部在售与待审核商品（卖家资格取消），返回撤下件数。
     * 调用方须已持有该卖家的用户行锁；加锁顺序为 用户 → 商品 → 审核队列，与下单、审核一致。
     * 逐件加锁后重新判断状态：查询编号之后才提交的审核结果（例如刚通过变为在售）也会被撤下。
     */
    public int withdrawAll(Long sellerId, String reason) {
        int withdrawn = 0;
        for (Long id : items.findIdsBySellerAndStatusIn(sellerId, WITHDRAWABLE)) {
            Item item = items.lockById(id).orElseThrow(ItemNotFoundException::new);
            if (!WITHDRAWABLE.contains(item.getStatus())) continue;
            moderation.supersedeItem(id);
            item.setStatus(ItemStatus.OFF_SHELF);
            item.setOffShelfReason(reason);
            item.setUpdatedAt(now());
            withdrawn++;
        }
        return withdrawn;
    }

    /**
     * 订单取消、超时或退款时释放被占用的商品，返回是否释放成功（商品不在交易中则为 false）。
     * 调用方须已持有卖家行锁。卖家资格已取消时商品直接下架，不回到公开在售；
     * 账号禁用是可撤销的状态，商品回到在售，禁用期间由搜索过滤与下单检查拦住。
     */
    public boolean releaseLocked(Long itemId, Long sellerId) {
        User seller = users.findById(sellerId).orElseThrow(() -> new BusinessException("用户不存在"));
        em.refresh(seller); // 读取加锁后的已提交状态，而不是持久化上下文里的旧值
        boolean suspended = seller.getSellerStatus() == SellerStatus.SUSPENDED;
        if (items.transition(itemId, ItemStatus.LOCKED, suspended ? ItemStatus.OFF_SHELF : ItemStatus.ON_SALE, now()) == 0) {
            return false;
        }
        if (suspended) items.findById(itemId).orElseThrow(ItemNotFoundException::new).setOffShelfReason("SELLER_SUSPENDED");
        return true;
    }

    /** 管理员审核通过：待审核 -> 在售。 */
    public void approve(Long itemId) {
        Item item = items.lockById(itemId).orElseThrow(ItemNotFoundException::new);
        moderation.decideItem(item, true, null);
    }

    /** 管理员审核驳回：待审核 -> 审核驳回，必须填写理由。 */
    public void reject(Long itemId, String reason) {
        if (reason == null || reason.isBlank() || reason.trim().length() > 200) {
            throw new BusinessException("驳回理由须为 1-200 个字符");
        }
        Item item = items.lockById(itemId).orElseThrow(ItemNotFoundException::new);
        moderation.decideItem(item, false, reason.trim());
    }

    @Transactional(readOnly = true)
    public Page<Item> pendingPage(int page) {
        return items.findByStatusOrderByCreatedAtAsc(ItemStatus.PENDING, PageRequest.of(Math.max(page, 0), 10));
    }

    @Transactional(readOnly = true)
    public List<Item> listBySeller(Long sellerId) {
        return items.findBySellerIdOrderByCreatedAtDesc(sellerId);
    }

    /** 首页搜索：只展示启用卖家的在售商品；分类、关键字(标题/描述)、价格区间、排序、分页。 */
    @Transactional(readOnly = true)
    public Page<Item> search(Long categoryId, String keyword, BigDecimal min, BigDecimal max, String sort, int page) {
        Specification<Item> spec = (root, query, cb) -> {
            List<Predicate> ps = new ArrayList<>();
            ps.add(cb.equal(root.get("status"), ItemStatus.ON_SALE));
            // 禁用账号的商品不出现在列表里（禁用可撤销，所以不改商品状态，只在读取时过滤）
            ps.add(cb.isTrue(root.get("seller").get("enabled")));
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
            if (sort == null || (!sort.equals("price_asc") && !sort.equals("price_desc"))) {
                query.orderBy(cb.desc(cb.coalesce(root.<LocalDateTime>get("refreshedAt"),
                        root.<LocalDateTime>get("createdAt"))), cb.desc(root.get("id")));
            }
            return cb.and(ps.toArray(Predicate[]::new));
        };
        Sort order = switch (sort == null ? "" : sort) {
            case "price_asc" -> Sort.by("price").ascending().and(Sort.by("id").descending());
            case "price_desc" -> Sort.by("price").descending().and(Sort.by("id").descending());
            default -> Sort.unsorted();
        };
        return items.findAll(spec, PageRequest.of(Math.max(page, 0), PAGE_SIZE, order));
    }

    private static String escapeLike(String s) {
        return s.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    /** 详情：公开状态任何人可看；非公开商品仅卖家本人或具备审核权限的用户可看。 */
    @Transactional(readOnly = true)
    public Item getVisible(Long itemId, Long viewerId) {
        Item item = items.findById(itemId).orElseThrow(() -> new ItemNotFoundException());
        if (PUBLIC.contains(item.getStatus())
                || (viewerId != null && viewerId.equals(item.getSeller().getId()))
                || permissions.has(viewerId, AdminPermission.REVIEW)) {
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

    /**
     * 发布前置条件：已通过校园认证 + 卖家资格已通过。两条分开报，前端才能给出"去认证"或"去申请"。
     * 用 403（{@link ForbiddenException}）而不是 409：身份已确定，只是缺前置资格，重试也不会成功。
     */
    static void requirePublishPermission(User seller) {
        if (seller.getCampusVerifiedAt() == null) {
            throw new ForbiddenException("campus-unverified", "请先完成校园认证后再发布商品");
        }
        if (seller.getSellerStatus() == null || !seller.getSellerStatus().canPublish()) {
            String why = seller.getSellerStatus() == SellerStatus.PENDING ? "卖家资格正在审核中，通过后即可发布"
                    : seller.getSellerStatus() == SellerStatus.SUSPENDED ? "卖家资格已被取消，如有疑问请联系管理员"
                    : "请先申请卖家资格并通过审核后再发布商品";
            throw new ForbiddenException("seller-not-approved", why);
        }
    }

    public static class ItemNotFoundException extends RuntimeException {
        public ItemNotFoundException() { super("商品不存在或不可见"); }
    }
}
