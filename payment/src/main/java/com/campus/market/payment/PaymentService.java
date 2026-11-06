package com.campus.market.payment;

import com.campus.market.service.BusinessException;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 支付模块的唯一对外入口。订单模块只能通过它发起与查询支付，不能直接碰支付单表或渠道。
 *
 * <p>{@link #pay} 的步骤与保证：
 * <ol>
 *   <li>先按订单取事务级咨询锁，使同一订单的支付串行；再按"订单-付款人-已失败次数"生成幂等键，用 ON CONFLICT DO NOTHING 插入支付单。
 *       同一次尝试被重复提交（双击、网络重试）时，后到的插入冲突，直接读出已有支付单返回，<b>不会再次向渠道扣款</b>。</li>
 *   <li>只有插入成功的那次调用才向渠道扣款。渠道结果用条件更新写回：仅当仍为 CREATED 才生效。</li>
 *   <li>一张订单同一时刻最多一张进行中或已成功的支付单（部分唯一索引兜底）。</li>
 * </ol>
 * 整个方法在调用方的事务内执行：订单模块在同一事务里把订单置为已付款，两者同成功同失败。
 * 取舍：渠道调用发生在数据库事务内，真实渠道会让事务变长，真实接入时应改为"先落库、事务外调用、回调确认"；
 * 模拟渠道是同步且无外部延迟的，所以这里可以接受。
 */
@Service
public class PaymentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);
    private static final DateTimeFormatter NO_FMT = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
    private static final SecureRandom RANDOM = new SecureRandom();

    private final PaymentRepository payments;
    private final PaymentChannel channel;

    public PaymentService(PaymentRepository payments, PaymentChannel channel) {
        this.payments = payments;
        this.channel = channel;
    }

    @Transactional
    public PaymentResult pay(PaymentCommand cmd) {
        payments.lockOrderForPayment(cmd.orderId()); // 同一订单的支付串行执行，见该方法注释
        long failedBefore = payments.countByOrderIdAndStatus(cmd.orderId(), PaymentStatus.FAILED);
        String key = "pay:" + cmd.orderId() + ":" + cmd.payerId() + ":" + failedBefore;

        // 已成功的订单再次支付：返回已有成功结果，不再扣款。
        Payment succeeded = payments.findByOrderIdOrderByCreatedAtDesc(cmd.orderId()).stream()
                .filter(p -> p.getStatus() == PaymentStatus.SUCCEEDED).findFirst().orElse(null);
        if (succeeded != null) {
            if (!succeeded.getPayerId().equals(cmd.payerId())) {
                throw new BusinessException("该订单已由他人完成支付");
            }
            return PaymentResult.of(succeeded, true);
        }

        int inserted = payments.insertIfAbsent(newPaymentNo(), cmd.orderId(), cmd.payerId(), key, channel.name(),
                cmd.amount());
        Payment p = payments.findByIdempotencyKey(key)
                .orElseThrow(() -> new IllegalStateException("幂等插入后读不到支付单，key=" + key));
        if (inserted == 0) {
            return PaymentResult.of(p, true); // 同一次尝试的重放，不再扣款
        }

        PaymentChannel.ChargeResult r = channel.charge(p.getPaymentNo(), p.getAmount());
        LocalDateTime now = LocalDateTime.now();
        int changed = r.success()
                ? payments.markSucceeded(p.getId(), r.channelTradeNo(), now)
                : payments.markFailed(p.getId(), r.failureReason(), now);
        if (changed == 0) {
            throw new IllegalStateException("支付单已被他人处理，paymentNo=" + p.getPaymentNo());
        }
        if (!r.success()) {
            log.info("支付失败 paymentNo={} reason={}", p.getPaymentNo(), r.failureReason());
        }
        return PaymentResult.of(payments.findById(p.getId()).orElseThrow(), false);
    }

    @Transactional(readOnly = true)
    public List<Payment> history(Long orderId) {
        return payments.findByOrderIdOrderByCreatedAtDesc(orderId);
    }

    private static String newPaymentNo() {
        return "P" + LocalDateTime.now().format(NO_FMT) + String.format("%06d", RANDOM.nextInt(1_000_000));
    }
}
