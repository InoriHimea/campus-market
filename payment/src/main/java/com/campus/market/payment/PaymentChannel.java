package com.campus.market.payment;

import java.math.BigDecimal;

/**
 * 支付渠道的抽象。支付模块只依赖这个接口，不知道具体渠道；换成真实渠道只需新增一个实现并配置名称，
 * 不改订单与支付单的任何代码。实现必须自行保证对同一 paymentNo 的重复调用是安全的（渠道侧幂等）。
 */
public interface PaymentChannel {

    /** 渠道名称，写入支付单的 channel 列。 */
    String name();

    /** 向渠道发起扣款。同步渠道直接返回结果；异步渠道将来可扩展为返回"处理中"。 */
    ChargeResult charge(String paymentNo, BigDecimal amount);

    /** 渠道返回结果。成功必须带渠道流水号，失败必须带原因。 */
    record ChargeResult(boolean success, String channelTradeNo, String failureReason) {

        public static ChargeResult ok(String channelTradeNo) {
            return new ChargeResult(true, channelTradeNo, null);
        }

        public static ChargeResult fail(String reason) {
            return new ChargeResult(false, null, reason);
        }
    }
}
