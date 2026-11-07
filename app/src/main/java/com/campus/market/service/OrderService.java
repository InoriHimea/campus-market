package com.campus.market.service;

import com.campus.market.config.AppProperties;
import com.campus.market.domain.*;
import com.campus.market.ledger.LedgerService;
import com.campus.market.payment.PaymentCommand;
import com.campus.market.payment.PaymentResult;
import com.campus.market.payment.PaymentService;
import com.campus.market.repository.ItemRepository;
import com.campus.market.repository.OrderRepository;
import com.campus.market.repository.UserRepository;
import com.campus.market.repository.PriceOfferRepository;
import java.time.Clock;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 订单状态机：
 * <pre>
 * PENDING_PAYMENT --pay(经支付模块，入担保账)--> PAID --confirm 或 面交核销(放款给卖家)--> COMPLETED
 * PENDING_PAYMENT --cancel/超时--> CANCELLED
 * PAID --refund(卖家，资金回渠道)--> REFUNDED
 * </pre>
 * 商品随之：ON_SALE --下单--> LOCKED --完成--> SOLD；取消/退款 LOCKED --> ON_SALE（卖家已被禁用或取消资格时 --> OFF_SHELF）。
 * 卖家被禁用后不接受新订单与付款：其无法登录核销或退款，担保资金将无人处理。
 * 已付款之后的三条出路（确认收货、核销、退款）都是对 status='PAID' 的条件更新，同一订单只有一条能成功，
 * 输的一方更新 0 行；订单状态、商品状态、账本分录在同一事务内，同成功同失败。
 */
@Service
@Transactional
public class OrderService {

    /** 核销结果。失败不抛异常：错误次数必须随事务提交，抛 BusinessException 会把计数一起回滚，等于没有限流。 */
    public record VerifyOutcome(boolean verified, int remainingAttempts, boolean locked) {}

    private static final DateTimeFormatter NO_FMT = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
    private static final SecureRandom RANDOM = new SecureRandom();

    private final OrderRepository orders;
    private final ItemRepository items;
    private final UserRepository users;
    private final PaymentService payments;
    private final MeetupService meetups;
    private final LedgerService ledger;
    private final VerifyCodeService codes;
    private final AppProperties props;
    private final PriceOfferRepository offers;
    private final Clock clock;
    private final CreditService credit;
    private final com.campus.market.integration.AnalyticsRecorder analytics;
    private final ItemService itemService;
    @jakarta.persistence.PersistenceContext
    private jakarta.persistence.EntityManager em;

    public OrderService(OrderRepository orders, ItemRepository items, UserRepository users,
                        PaymentService payments, MeetupService meetups, LedgerService ledger,
                        VerifyCodeService codes, AppProperties props, PriceOfferRepository offers, Clock clock,
                        CreditService credit, com.campus.market.integration.AnalyticsRecorder analytics,
                        ItemService itemService) {
        this.orders = orders;
        this.items = items;
        this.users = users;
        this.payments = payments;
        this.meetups = meetups;
        this.ledger = ledger;
        this.codes = codes;
        this.props = props;
        this.offers = offers;
        this.clock = clock;
        this.credit = credit;
        this.analytics = analytics;
        this.itemService = itemService;
    }

    /**
     * 下单。并发控制核心：用条件 UPDATE 把商品从 ON_SALE 改为 LOCKED。
     * PostgreSQL 在 READ COMMITTED 下对被更新行加行锁，后到的事务会等待前一事务提交，
     * 然后重新判断 WHERE status='ON_SALE'，此时已不满足，受影响行数为 0，下单失败。
     * 订单表上还有部分唯一索引 uk_orders_item_active 作为最后一道兜底。
     * 下单必须选择一个启用中的校内面交点，订单保存其名称快照。
     */
    public TradeOrder place(Long buyerId, Long itemId, Long meetupPointId, Long offerId) {
        Item snapshot = items.findById(itemId).orElseThrow(() -> new BusinessException("商品不存在"));
        credit.lockUsers(List.of(buyerId, snapshot.getSeller().getId()));
        Item item = items.lockById(itemId).orElseThrow(() -> new BusinessException("商品不存在"));
        // The seller-id snapshot populated the persistence context before waiting for locks.
        // Refresh under the acquired item lock so price and negotiability are the committed snapshot.
        em.refresh(item);
        if (item.getSeller().getId().equals(buyerId)) {
            throw new BusinessException("不能购买自己发布的商品");
        }
        requireSellerEnabled(item.getSeller());
        PriceOffer offer = offerId == null ? null : offers.lockById(offerId)
                .orElseThrow(() -> new BusinessException("报价不存在"));
        if (offer != null && (!offer.getItem().getId().equals(itemId)
                || !offer.getBuyer().getId().equals(buyerId)
                || !offer.getMeetupPoint().getId().equals(meetupPointId)
                || offer.getStatus() != PriceOffer.Status.PENDING
                || !offer.getExpiresAt().isAfter(LocalDateTime.ofInstant(clock.instant(), ZoneId.of("Asia/Shanghai")))
                || !item.isNegotiable())) {
            throw new BusinessException("报价已失效或已处理");
        }
        MeetupPoint point = meetups.requireEnabled(meetupPointId);
        int updated = items.transition(itemId, ItemStatus.ON_SALE, ItemStatus.LOCKED, LocalDateTime.now());
        if (updated == 0) {
            throw new BusinessException("手慢了，该商品已被他人下单或已下架");
        }
        // 用真实实体而不是 getReferenceById 的懒代理：返回值会被控制器在事务之外映射成 DTO，代理那时已无会话。
        TradeOrder order = new TradeOrder();
        order.setOrderNo(newOrderNo());
        order.setItem(item);
        order.setBuyer(users.findById(buyerId).orElseThrow(() -> new BusinessException("用户不存在")));
        order.setSeller(item.getSeller());
        order.setAmount(offer == null ? item.getPrice() : offer.getAmount());
        order.setMeetupPoint(point.getId(), point.getName());
        order.setStatus(OrderStatus.PENDING_PAYMENT);
        order = orders.save(order);
        if (offer != null) {
            // ItemRepository.transition clears the persistence context: merge the accepted offer explicitly.
            offer.setStatus(PriceOffer.Status.ACCEPTED);
            offer.setOrder(order);
            offers.saveAndFlush(offer);
        }
        // Reservations permanently invalidate competing quotes, even if this order is later cancelled.
        offers.expirePendingForItem(itemId, PriceOffer.Status.PENDING, PriceOffer.Status.EXPIRED);
        analytics.record("order.created", java.util.Map.of("itemId", itemId.toString(), "orderId", order.getId().toString()));
        return order;
    }

    /**
     * 付款：先校验订单属于该买家且仍待付款，再交给支付模块扣款，成功后把订单置为已付款并在账本记一笔"入担保"。
     * 这些步骤在同一事务内：支付失败时订单保持待付款，买家可以重试；支付成功但订单更新零行
     * （例如订单刚被超时扫描取消）则抛出异常，整个事务回滚，包括刚写入的支付单，不会出现"扣了款订单却是已取消"。
     * 返回支付结果，由调用方决定如何向用户呈现。
     */
    public PaymentResult pay(Long buyerId, Long orderId) {
        TradeOrder order = orders.findById(orderId)
                .orElseThrow(() -> new BusinessException("订单不存在、不属于你或当前状态不能付款"));
        if (!order.getBuyer().getId().equals(buyerId) || order.getStatus() != OrderStatus.PENDING_PAYMENT) {
            throw new BusinessException("订单不存在、不属于你或当前状态不能付款");
        }
        lockParticipants(order);
        requireSellerEnabled(order.getSeller());
        PaymentResult result = payments.pay(new PaymentCommand(orderId, buyerId, order.getAmount()));
        if (!result.succeeded()) {
            return result; // 失败：订单保持待付款，支付单记录失败原因
        }
        if (orders.markPaid(orderId, buyerId, LocalDateTime.now()) == 0) {
            throw new BusinessException("订单状态已变化（可能刚被取消），本次付款未生效");
        }
        ledger.recordPayment(orderId, order.getAmount(), "付款入担保 " + order.getOrderNo());
        analytics.record("payment.succeeded", java.util.Map.of("itemId", order.getItem().getId().toString(), "orderId", orderId.toString()));
        return result;
    }

    /** 取消订单(仅待付款)，并释放商品（卖家已被处置时直接下架）。两个更新在同一事务内。 */
    public void cancel(Long buyerId, Long orderId) {
        TradeOrder order = orders.findById(orderId).orElseThrow(() -> new BusinessException("订单不存在"));
        lockParticipants(order);
        if (orders.markCancelled(orderId, buyerId, LocalDateTime.now()) == 0) {
            throw new BusinessException("订单不属于你或当前状态不能取消(已付款订单不可取消，请联系卖家退款)");
        }
        if (!itemService.releaseLocked(order.getItem().getId(), order.getSeller().getId())) {
            throw new IllegalStateException("订单取消时商品不在锁定状态，数据不一致");
        }
        credit.cancelled(order);
    }

    /** 买家确认收货：已付款 -> 已完成，商品 LOCKED -> SOLD，担保款放给卖家。 */
    public void confirm(Long buyerId, Long orderId) {
        TradeOrder order = orders.findById(orderId).orElseThrow(() -> new BusinessException("订单不存在"));
        lockParticipants(order);
        if (orders.markCompleted(orderId, buyerId, LocalDateTime.now()) == 0) {
            throw new BusinessException("订单不属于你或当前状态不能确认收货");
        }
        completeSale(order);
    }

    /**
     * 买家生成面交核销码（已付款订单）。重复调用会生成新码并使旧码作废、错误计数清零。
     * 返回明文，仅此一次展示给买家；库里只存 HMAC，之后无法还原。
     */
    public String issueVerifyCode(Long buyerId, Long orderId) {
        TradeOrder order = orders.findById(orderId).orElseThrow(() -> new BusinessException("订单不存在"));
        lockParticipants(order);
        String code = codes.newCode();
        if (orders.setVerifyCode(orderId, buyerId, codes.hash(orderId, code)) == 0) {
            throw new BusinessException("订单不属于你或当前状态不能生成核销码（仅已付款订单可生成）");
        }
        return code;
    }

    /**
     * 卖家面交核销：买家当面出示核销码，卖家输入，匹配则订单完成、担保款放给卖家。
     * 比较、状态迁移是同一条条件更新，错误次数上限也在这条语句里判断，所以并发猜测不会越过上限。
     * 错误时累加该码的失败次数并返回结果（不抛异常，保证计数提交）；达到上限后该码锁定，
     * 此时买家仍可确认收货或重新生成新码，卖家仍可退款。
     */
    public VerifyOutcome verify(Long sellerId, Long orderId, String code) {
        TradeOrder order = orders.findById(orderId)
                .orElseThrow(() -> new BusinessException("订单不存在、不属于你或当前状态不能核销"));
        lockParticipants(order);
        if (!order.getSeller().getId().equals(sellerId) || order.getStatus() != OrderStatus.PAID) {
            throw new BusinessException("订单不存在、不属于你或当前状态不能核销");
        }
        if (!order.isHasVerifyCode()) {
            throw new BusinessException("买家还没有生成核销码，请让买家在“我买到的”订单里生成");
        }
        int max = props.getVerify().getMaxFailures();
        if (order.getVerifyFailures() >= max) {
            return new VerifyOutcome(false, 0, true);
        }
        String trimmed = code == null ? "" : code.trim();
        if (!VerifyCodeService.isWellFormed(trimmed)) {
            throw new BusinessException("核销码为 " + VerifyCodeService.CODE_LENGTH + " 位数字");
        }
        if (orders.markVerified(orderId, sellerId, codes.hash(orderId, trimmed), max, LocalDateTime.now()) == 1) {
            completeSale(order);
            return new VerifyOutcome(true, 0, false);
        }
        // 没核销成功：码错了，或在这期间订单被买家确认/卖家退款，或失败次数被并发请求用尽。
        if (orders.addVerifyFailure(orderId, sellerId, max) == 0) {
            TradeOrder now = orders.findById(orderId).orElseThrow();
            if (now.getStatus() != OrderStatus.PAID || !now.isHasVerifyCode()) {
                throw new BusinessException("订单状态已变化，核销未生效");
            }
            return new VerifyOutcome(false, 0, true);
        }
        int failures = orders.findById(orderId).orElseThrow().getVerifyFailures();
        return new VerifyOutcome(false, Math.max(max - failures, 0), failures >= max);
    }

    /**
     * 卖家退款（已付款订单，例如无法如约面交）：已付款 -> 已退款，释放商品（卖家已被处置时下架），担保款回渠道。
     * 与买家确认收货、卖家核销竞争同一行，由条件更新串行化：先到者生效，后到者更新 0 行报错。
     */
    public void refund(Long sellerId, Long orderId) {
        TradeOrder order = orders.findById(orderId)
                .orElseThrow(() -> new BusinessException("订单不存在、不属于你或当前状态不能退款"));
        lockParticipants(order);
        if (orders.markRefunded(orderId, sellerId, LocalDateTime.now()) == 0) {
            throw new BusinessException("订单不属于你或当前状态不能退款（仅已付款订单可退款）");
        }
        if (!itemService.releaseLocked(order.getItem().getId(), order.getSeller().getId())) {
            throw new IllegalStateException("退款时商品不在锁定状态，数据不一致");
        }
        ledger.refund(orderId, order.getAmount(), "退款回渠道 " + order.getOrderNo());
    }

    /** 交易完成的共同收尾：商品 LOCKED -> SOLD，担保款放给卖家。确认收货与面交核销共用。 */
    private void completeSale(TradeOrder order) {
        if (items.transition(order.getItem().getId(), ItemStatus.LOCKED, ItemStatus.SOLD, LocalDateTime.now()) == 0) {
            throw new IllegalStateException("交易完成时商品不在锁定状态，数据不一致");
        }
        ledger.release(order.getId(), order.getSeller().getId(), order.getAmount(), "放款给卖家 " + order.getOrderNo());
        credit.completed(order);
    }

    @Transactional(readOnly = true)
    public List<TradeOrder> listBought(Long buyerId) {
        return orders.findByBuyerIdOrderByCreatedAtDesc(buyerId);
    }

    @Transactional(readOnly = true)
    public List<TradeOrder> listSold(Long sellerId) {
        return orders.findBySellerIdOrderByCreatedAtDesc(sellerId);
    }

    private void lockParticipants(TradeOrder order) {
        credit.lockUsers(List.of(order.getBuyer().getId(), order.getSeller().getId()));
    }

    /**
     * 卖家被禁用后无法登录核销或退款，不能再接受新订单或付款，否则担保资金无人处理。
     * 调用方已持有参与者行锁；刷新实体，避免使用加锁前读入持久化上下文的旧状态。
     */
    private void requireSellerEnabled(User seller) {
        em.refresh(seller);
        if (!seller.isEnabled()) {
            throw new BusinessException("卖家账号已停用，暂不能交易");
        }
    }

    private static String newOrderNo() {
        return LocalDateTime.now().format(NO_FMT) + String.format("%06d", RANDOM.nextInt(1_000_000));
    }
}
