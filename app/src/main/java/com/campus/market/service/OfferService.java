package com.campus.market.service;

import com.campus.market.domain.*;
import com.campus.market.repository.*;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class OfferService {
    private final PriceOfferRepository offers;
    private final ItemRepository items;
    private final UserRepository users;
    private final MeetupService meetups;
    private final OrderService orders;
    private final TradingEvents events;
    private final ChatService chat;
    private final Clock clock;
    private final CreditService credit;

    public OfferService(PriceOfferRepository offers, ItemRepository items, UserRepository users,
                        MeetupService meetups, OrderService orders, TradingEvents events, ChatService chat, Clock clock,
                        CreditService credit) {
        this.offers = offers;
        this.items = items;
        this.users = users;
        this.meetups = meetups;
        this.orders = orders;
        this.events = events;
        this.chat = chat;
        this.clock = clock;
        this.credit = credit;
    }

    public PriceOffer create(Long buyerId, Long itemId, BigDecimal amount, Long meetupPointId) {
        if (amount == null || amount.signum() <= 0 || amount.stripTrailingZeros().scale() > 2
                || amount.compareTo(new BigDecimal("99999999.99")) > 0) {
            throw new BusinessException("报价须为正数，最多两位小数且不超过99999999.99");
        }
        Item item = items.lockById(itemId).orElseThrow(() -> new BusinessException("商品不存在"));
        if (item.getStatus() != ItemStatus.ON_SALE || !item.isNegotiable()) {
            throw new BusinessException("只有在售且支持议价的商品可以报价");
        }
        if (item.getSeller().getId().equals(buyerId)) throw new BusinessException("不能给自己的商品报价");
        PriceOffer offer = new PriceOffer();
        offer.setItem(item);
        offer.setBuyer(users.findById(buyerId).orElseThrow(() -> new BusinessException("用户不存在")));
        offer.setMeetupPoint(meetups.requireEnabled(meetupPointId));
        offer.setAmount(amount.setScale(2));
        offer.setCreatedAt(LocalDateTime.ofInstant(clock.instant(), ZoneId.of("Asia/Shanghai")));
        offer.setExpiresAt(offer.getCreatedAt().plusHours(24));
        offer = offers.save(offer);
        chat.system(itemId, buyerId, "买家报价 ¥" + offer.getAmount().toPlainString() + "，24小时内有效");
        events.changed(item.getSeller().getId(), "OFFER", "/items/" + itemId);
        return offer;
    }

    public List<PriceOffer> forItem(Long viewerId, Long itemId) {
        Item item = items.findById(itemId).orElseThrow(() -> new BusinessException("商品不存在"));
        offers.expireVisible(viewerId, LocalDateTime.ofInstant(clock.instant(), ZoneId.of("Asia/Shanghai")), PriceOffer.Status.PENDING, PriceOffer.Status.EXPIRED);
        return item.getSeller().getId().equals(viewerId)
                ? offers.findByItemIdOrderByCreatedAtDesc(itemId)
                : offers.findByItemIdAndBuyerIdOrderByCreatedAtDesc(itemId, viewerId);
    }

    public List<PriceOffer> mine(Long viewerId, String tab) {
        if (!"buy".equals(tab) && !"sell".equals(tab)) throw new BusinessException("tab须为buy或sell");
        offers.expireVisible(viewerId, LocalDateTime.ofInstant(clock.instant(), ZoneId.of("Asia/Shanghai")), PriceOffer.Status.PENDING, PriceOffer.Status.EXPIRED);
        return "sell".equals(tab) ? offers.findByItemSellerIdOrderByCreatedAtDesc(viewerId)
                : offers.findByBuyerIdOrderByCreatedAtDesc(viewerId);
    }

    @Transactional(noRollbackFor = ExpiredOfferException.class)
    public TradeOrder accept(Long sellerId, Long offerId) {
        PriceOffer snapshot = offers.findById(offerId).orElseThrow(() -> new BusinessException("报价不存在"));
        credit.lockUsers(List.of(snapshot.getBuyer().getId(), snapshot.getItem().getSeller().getId()));
        PriceOffer offer = ownedPending(sellerId, offerId);
        TradeOrder order = orders.place(offer.getBuyer().getId(), offer.getItem().getId(),
                offer.getMeetupPoint().getId(), offerId);
        chat.system(offer.getItem().getId(), offer.getBuyer().getId(),
                "卖家接受报价 ¥" + offer.getAmount().toPlainString() + "，已生成待付款订单 " + order.getOrderNo());
        events.changed(offer.getBuyer().getId(), "OFFER", "/my/orders?tab=buy");
        events.changed(sellerId, "OFFER", "/my/orders?tab=sell");
        return order;
    }

    @Transactional(noRollbackFor = ExpiredOfferException.class)
    public void reject(Long sellerId, Long offerId) {
        PriceOffer offer = ownedPending(sellerId, offerId);
        offer.setStatus(PriceOffer.Status.REJECTED);
        chat.system(offer.getItem().getId(), offer.getBuyer().getId(), "卖家拒绝了报价 ¥" + offer.getAmount().toPlainString());
        events.changed(offer.getBuyer().getId(), "OFFER", "/items/" + offer.getItem().getId());
    }

    private PriceOffer ownedPending(Long sellerId, Long offerId) {
        // Read only the immutable item id first; all mutations lock item -> offer -> conversation.
        PriceOffer snapshot = offers.findById(offerId).orElseThrow(() -> new BusinessException("报价不存在"));
        Item item = items.lockById(snapshot.getItem().getId()).orElseThrow(() -> new BusinessException("商品不存在"));
        entityManager.refresh(item, jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
        if (!item.getSeller().getId().equals(sellerId)) throw new BusinessException("只有卖家可以处理报价");
        // The initial find may have populated the first-level cache before another acceptance committed.
        // Refresh the locked row so repeated/concurrent acceptance always observes its terminal status.
        PriceOffer offer = offers.lockById(offerId).orElseThrow(() -> new BusinessException("报价不存在"));
        entityManager.refresh(offer, jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
        if (offer.getStatus() != PriceOffer.Status.PENDING) throw new BusinessException("报价已失效或已处理");
        if (!offer.getExpiresAt().isAfter(LocalDateTime.ofInstant(clock.instant(), ZoneId.of("Asia/Shanghai")))) {
            offer.setStatus(PriceOffer.Status.EXPIRED);
            throw new ExpiredOfferException("报价已过期");
        }
        if (item.getStatus() != ItemStatus.ON_SALE || !item.isNegotiable()) {
            offer.setStatus(PriceOffer.Status.EXPIRED);
            throw new ExpiredOfferException("商品当前不能接受报价");
        }
        return offer;
    }

    private static class ExpiredOfferException extends BusinessException {
        ExpiredOfferException(String message) { super(message); }
    }

    @jakarta.persistence.PersistenceContext
    private jakarta.persistence.EntityManager entityManager;
}
