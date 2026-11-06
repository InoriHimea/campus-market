package com.campus.market.service;

import com.campus.market.config.AppProperties;
import com.campus.market.domain.ItemStatus;
import com.campus.market.domain.TradeOrder;
import com.campus.market.repository.ItemRepository;
import com.campus.market.repository.OrderRepository;
import java.time.LocalDateTime;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 待付款订单超时自动取消。
 * <p>每个订单在独立事务内处理：订单置为已取消(EXPIRED)与商品 LOCKED -> ON_SALE 必须同成功同失败；
 * 单个订单失败不影响同批其他订单。两个更新都是条件 UPDATE，与买家同时付款/取消的竞争由行锁串行化，
 * 输给买家的一方更新 0 行，直接跳过，不会出现"已付款又被取消"。
 */
@Service
public class OrderExpiryService {

    private static final Logger log = LoggerFactory.getLogger(OrderExpiryService.class);
    /** 单次扫描最多处理的订单数；积压时靠下一轮继续。 */
    static final int BATCH = 200;

    private final OrderRepository orders;
    private final ItemRepository items;
    private final AppProperties props;
    private final TransactionTemplate tx;
    private final CreditService credit;

    public OrderExpiryService(OrderRepository orders, ItemRepository items, AppProperties props,
                              TransactionTemplate tx, CreditService credit) {
        this.orders = orders;
        this.items = items;
        this.props = props;
        this.tx = tx;
        this.credit = credit;
    }

    /** 定时入口。fixedDelay：上一轮结束后再等一个间隔，避免扫描重叠。 */
    @Scheduled(fixedDelayString = "${app.order.expire-scan-interval}",
            initialDelayString = "${app.order.expire-scan-interval}")
    public void scheduledScan() {
        try {
            int n = expireDueOrders();
            if (n > 0) {
                log.info("已自动取消 {} 个超时未付款订单", n);
            }
        } catch (RuntimeException e) {
            // 扫描失败不能让调度线程退出：记录后等下一轮。
            log.error("超时订单扫描失败", e);
        }
    }

    /** 扫描并取消所有已到期订单，返回实际取消的数量。可被测试直接调用。 */
    public int expireDueOrders() {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime cutoff = now.minus(props.getOrder().getPaymentTimeout());
        List<Long> ids = orders.findExpiredPendingIds(cutoff, PageRequest.of(0, BATCH));
        int expired = 0;
        for (Long id : ids) {
            try {
                if (Boolean.TRUE.equals(tx.execute(status -> expireOne(id, cutoff, now)))) {
                    expired++;
                }
            } catch (RuntimeException e) {
                log.error("订单 {} 超时取消失败，留待下一轮", id, e);
            }
        }
        return expired;
    }

    /** 在调用方事务内取消单个到期订单。返回 false 表示订单已被买家付款/取消，无需处理。 */
    private boolean expireOne(Long orderId, LocalDateTime cutoff, LocalDateTime now) {
        TradeOrder snapshot = orders.findById(orderId).orElseThrow();
        credit.lockUsers(List.of(snapshot.getBuyer().getId(), snapshot.getSeller().getId()));
        if (orders.markExpired(orderId, cutoff, now) == 0) {
            return false;
        }
        TradeOrder order = orders.findById(orderId).orElseThrow();
        if (items.transition(order.getItem().getId(), ItemStatus.LOCKED, ItemStatus.ON_SALE, now) == 0) {
            // 抛出即回滚上面的订单更新，保持订单与商品状态一致。
            throw new IllegalStateException("超时取消订单时商品不在锁定状态，数据不一致，orderId=" + orderId);
        }
        return true;
    }
}
