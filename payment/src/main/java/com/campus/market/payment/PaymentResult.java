package com.campus.market.payment;

/**
 * 支付模块对外返回的结果。{@code replayed} 为 true 表示这是对同一次尝试的重放（幂等命中），
 * 本次调用没有再次向渠道扣款。
 */
public record PaymentResult(Long paymentId, String paymentNo, PaymentStatus status, String channelTradeNo,
                            String failureReason, boolean replayed) {

    public boolean succeeded() { return status == PaymentStatus.SUCCEEDED; }

    static PaymentResult of(Payment p, boolean replayed) {
        return new PaymentResult(p.getId(), p.getPaymentNo(), p.getStatus(), p.getChannelTradeNo(),
                p.getFailureReason(), replayed);
    }
}
